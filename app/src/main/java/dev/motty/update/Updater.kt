package dev.motty.update

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where an install started from Settings › Updates stands. */
sealed interface InstallState {
    val tag: String

    data class Downloading(override val tag: String, val read: Long, val total: Long) : InstallState {
        val percent: Int get() = if (total > 0) (read * 100 / total).toInt() else 0
    }

    /** Handed to Android's installer, which asks the user to confirm. */
    data class Installing(override val tag: String) : InstallState

    /** Android needs the "Install unknown apps" permission for motty first. */
    data class NeedsPermission(val release: Release) : InstallState {
        override val tag: String get() = release.tag
    }

    data class Failed(override val tag: String, val message: String) : InstallState

    data class Finished(override val tag: String) : InstallState
}

/**
 * The updater behind Settings › Updates: checks GitHub for the latest stable release and, with
 * snapshots on, lists the pre-releases of main page by page. What it loaded stays in memory for
 * the process, so reopening the screen costs no request; "Check now" loads again. It never
 * checks in the background.
 */
object Updater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val github = GithubReleases()

    /** The latest stable release; null before the first check or when there is none. */
    var stable by mutableStateOf<Release?>(null)
        private set
    var stableChecked by mutableStateOf(false)
        private set
    var checking by mutableStateOf(false)
        private set
    var checkError by mutableStateOf<String?>(null)
        private set

    /** Every release loaded so far, newest first; snapshots are the pre-releases among them. */
    var releases by mutableStateOf<List<Release>>(emptyList())
        private set
    var allLoaded by mutableStateOf(false)
        private set
    var loadingPage by mutableStateOf(false)
        private set
    var listError by mutableStateOf<String?>(null)
        private set
    private var pagesLoaded = 0

    var query by mutableStateOf("")
        private set

    /** Older pages are loading because nothing loaded so far matches [query]. */
    var searchingOlder by mutableStateOf(false)
        private set
    private var searchJob: Job? = null

    var install by mutableStateOf<InstallState?>(null)
        private set

    val snapshots: List<Release> get() = releases.filter { it.prerelease }

    val installing: Boolean get() = install is InstallState.Downloading || install is InstallState.Installing

    fun installedBuild(context: Context): InstalledBuild {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return InstalledBuild(info.versionName.orEmpty(), PackageInfoCompat.getLongVersionCode(info))
    }

    /** Checks once per process when the screen opens; [check] forces it. */
    fun checkIfNeeded(withSnapshots: Boolean) {
        when {
            !stableChecked && !checking -> check(withSnapshots)
            withSnapshots && pagesLoaded == 0 && !loadingPage -> scope.launch { loadNextPage() }
        }
    }

    /** Asks GitHub for the latest stable release and, [withSnapshots], the newest builds again. */
    fun check(withSnapshots: Boolean) {
        if (checking) return
        checking = true
        checkError = null
        scope.launch {
            try {
                stable = withContext(Dispatchers.IO) { github.latestStable() }
                stableChecked = true
            } catch (error: UpdateException) {
                checkError = error.message
            } finally {
                checking = false
            }
            if (withSnapshots) {
                releases = emptyList()
                pagesLoaded = 0
                allLoaded = false
                loadNextPage()
                if (query.isNotBlank()) search(query)
            }
        }
    }

    /** Loads the next page of releases; false when there is none or it failed. */
    private suspend fun loadNextPage(): Boolean {
        if (allLoaded || loadingPage) return false
        loadingPage = true
        listError = null
        return try {
            val page = withContext(Dispatchers.IO) { github.page(pagesLoaded + 1) }
            pagesLoaded++
            releases = releases + page.filter { new -> releases.none { it.tag == new.tag } }
            if (page.size < GithubReleases.PER_PAGE) allLoaded = true
            page.isNotEmpty()
        } catch (error: UpdateException) {
            listError = error.message
            false
        } finally {
            loadingPage = false
        }
    }

    /** Snapshots that match [query], best first; the newest when the query is empty. */
    fun matches(): List<Release> = ReleaseSearch.search(query, snapshots)

    /**
     * Filters the snapshots by [text]. Unless a loaded snapshot matches every word exactly, older
     * pages are fetched (after a short pause for typing) until one does or every release is loaded.
     */
    fun search(text: String) {
        query = text
        searchJob?.cancel()
        searchingOlder = false
        if (text.isBlank()) return
        searchJob = scope.launch {
            delay(SEARCH_PAUSE_MS)
            while (!ReleaseSearch.hasExactMatch(text, snapshots) && !allLoaded) {
                searchingOlder = true
                if (!loadNextPage()) break
            }
            searchingOlder = false
        }
    }

    /**
     * Downloads, verifies and installs [release]. Without the "Install unknown apps" permission
     * it stops at [InstallState.NeedsPermission]; [resumeAfterPermission] continues.
     */
    fun install(context: Context, release: Release) {
        if (installing) return
        val app = context.applicationContext
        if (!ApkInstaller.canInstall(app)) {
            install = InstallState.NeedsPermission(release)
            return
        }
        install = InstallState.Downloading(release.tag, 0, release.apk?.size ?: -1)
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    ApkInstaller.fetchVerified(app, release) { read, total ->
                        val progress = InstallState.Downloading(release.tag, read, total)
                        val shown = install as? InstallState.Downloading
                        if (shown == null || shown.percent != progress.percent) install = progress
                    }
                }
                install = InstallState.Installing(release.tag)
                withContext(Dispatchers.IO) { ApkInstaller.install(app, apk, release.tag) }
            } catch (error: UpdateException) {
                install = InstallState.Failed(release.tag, error.message.orEmpty())
            } catch (error: java.io.IOException) {
                install = InstallState.Failed(release.tag, "Could not install: ${error.message}")
            }
        }
    }

    /** Back from Android's settings: install if the permission was granted meanwhile. */
    fun resumeAfterPermission(context: Context) {
        val waiting = install as? InstallState.NeedsPermission ?: return
        if (ApkInstaller.canInstall(context)) install(context, waiting.release)
    }

    /** From [InstallResultReceiver]: [error] is null when Android installed the build. */
    fun installFinished(tag: String, error: String?) {
        install = if (error == null) InstallState.Finished(tag) else InstallState.Failed(tag, error)
    }

    fun dismissInstall() {
        if (!installing) install = null
    }

    private const val SEARCH_PAUSE_MS = 400L
}
