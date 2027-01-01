package dev.motty.theme

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import dev.motty.update.GithubReleases
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The theme that is on, for the whole app: Compose screens read [current] (a state, so they redraw
 * when it changes) and terminals read [terminalColors]. Set up once by
 * [dev.motty.MottyApplication]; what is chosen is kept in shared preferences, what was downloaded
 * in the app's files.
 */
object Themes {
    private var resolved by mutableStateOf(BuiltInThemes.dark)

    /** Bumped on every choice, so settings rows that show one recompose. */
    private var choiceVersion by mutableIntStateOf(0)

    private var systemDark = true
    private var choice: ThemeChoice? = null
    private var cache: ThemeCache? = null
    private var catalog: ThemeCatalog? = null
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val loadedThemes = java.util.concurrent.ConcurrentHashMap<String, ThemeTokens>()

    /** The theme that is on. */
    val current: ThemeTokens get() = resolved

    /** The terminal colours of [current], for the render thread and the native terminal. */
    @Volatile
    var terminalColors: TerminalColors = BuiltInThemes.dark.terminal
        private set

    /** Bumped whenever [terminalColors] changes; a terminal that applied an older one is stale. */
    @Volatile
    var terminalRevision = 0
        private set

    fun init(context: Context) {
        if (choice != null) return
        val app = context.applicationContext
        val themeCache = ThemeCache(File(app.filesDir, "themes"))
        cache = themeCache
        catalog = ThemeCatalog(HttpTextFetcher, themeCache)
        choice = ThemeChoice(PrefsStore(app.getSharedPreferences("theme", Context.MODE_PRIVATE)))
        systemDark = isNight(app.resources.configuration)
        recompute()
    }

    /** Follows the phone's light or dark setting; call when an activity starts. */
    fun syncSystem(configuration: Configuration) {
        val dark = isNight(configuration)
        if (dark == systemDark) return
        systemDark = dark
        recompute()
    }

    /** Downloads themes through [fetcher] from now on; tests use it to run without GitHub. */
    fun useFetcher(fetcher: TextFetcher) {
        catalog = ThemeCatalog(fetcher, cache ?: return)
    }

    /** Whether the light or dark theme follows the phone's setting. */
    var followSystem: Boolean
        get() {
            choiceVersion
            return choice?.followSystem ?: false
        }
        set(value) {
            choice?.followSystem = value
            recompute()
        }

    /** The slot that is used right now: the single one, or dark or light following the phone. */
    val activeSlot: ThemeSlot
        get() {
            choiceVersion
            return choice?.activeSlot(systemDark) ?: ThemeSlot.SINGLE
        }

    /** The name of the theme chosen in [slot]. */
    fun nameOf(slot: ThemeSlot): String {
        choiceVersion
        return tokensFor(slot).name
    }

    /** Whether [id] is the theme chosen in [slot]. */
    fun isChosen(slot: ThemeSlot, id: String): Boolean {
        choiceVersion
        return tokensFor(slot).id == id
    }

    fun select(slot: ThemeSlot, theme: ThemeTokens) {
        choice?.select(slot, theme.id)
        recompute()
    }

    /** The downloaded themes, for the picker. */
    fun downloaded(): List<CachedTheme> = cache?.list().orEmpty()

    fun listLibrary(): ThemeList = catalog?.list() ?: ThemeList(emptyList(), "not ready")

    /** Downloads the library theme [name] into the cache. Blocking. */
    fun download(name: String): ThemeTokens {
        val theme = catalog?.download(name) ?: throw IOException("not ready")
        loadedThemes[theme.id] = theme
        return theme
    }

    /** A downloaded theme as tokens, or null if it is not there. */
    fun cached(id: String): ThemeTokens? = loaded(id)

    fun removeDownload(id: String) {
        cache?.remove(id)
        loadedThemes.remove(id)
        recompute()
    }

    fun idFor(name: String): String = cache?.idFor(name) ?: ""

    /** Calls [listener] after every change of the theme, on any thread. */
    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun tokensFor(slot: ThemeSlot): ThemeTokens {
        val id = choice?.id(slot) ?: ThemeChoice.defaultId(slot)
        return BuiltInThemes.byId(id) ?: loaded(id) ?: BuiltInThemes.byId(ThemeChoice.defaultId(slot))!!
    }

    /** A cached theme read once: screens ask for the chosen theme on every redraw. */
    private fun loaded(id: String): ThemeTokens? = loadedThemes[id] ?: cache?.load(id)?.also { loadedThemes[id] = it }

    private fun recompute() {
        val active = choice?.activeSlot(systemDark) ?: ThemeSlot.SINGLE
        val theme = tokensFor(active)
        resolved = theme
        terminalColors = theme.terminal
        terminalRevision++
        choiceVersion++
        listeners.forEach { it() }
    }

    private fun isNight(configuration: Configuration) =
        configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private class PrefsStore(private val prefs: SharedPreferences) : KeyValueStore {
        override fun getString(key: String) = prefs.getString(key, null)

        override fun putString(key: String, value: String) = prefs.edit { putString(key, value) }

        override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)

        override fun putBoolean(key: String, value: Boolean) = prefs.edit { putBoolean(key, value) }
    }
}

/** The app's [TextFetcher]: plain HTTPS with timeouts, and errors that say what to do. */
object HttpTextFetcher : TextFetcher {
    override fun get(url: String, maxBytes: Int): String {
        val connection = GithubReleases.open(url)
        connection.setRequestProperty("Accept", "application/vnd.github+json, text/plain")
        try {
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_FORBIDDEN || status == 429) {
                throw IOException("GitHub's rate limit is reached, try again in a few minutes")
            }
            if (status != HttpURLConnection.HTTP_OK) throw IOException("GitHub answered $status")
            val body = java.io.ByteArrayOutputStream()
            connection.inputStream.use { stream ->
                val buffer = ByteArray(8192)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    body.write(buffer, 0, read)
                    if (body.size() > maxBytes) throw IOException("the answer is too big")
                }
            }
            return body.toString(Charsets.UTF_8.name())
        } catch (error: UnknownHostException) {
            throw IOException("no connection", error)
        } finally {
            connection.disconnect()
        }
    }
}
