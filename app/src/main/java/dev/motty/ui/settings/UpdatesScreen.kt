package dev.motty.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.motty.data.AppSettings
import dev.motty.update.ApkInstaller
import dev.motty.update.GithubReleases
import dev.motty.update.InstallState
import dev.motty.update.InstalledBuild
import dev.motty.update.Relation
import dev.motty.update.Release
import dev.motty.update.Updater
import dev.motty.update.dateText
import dev.motty.ui.design.Badge
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Icon
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyDialog
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.Refreshable
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.SmallButton
import dev.motty.ui.design.Spinner
import dev.motty.ui.design.SwitchRow
import dev.motty.ui.design.TextAction

/** How many snapshots the list shows without a search. */
private const val NEWEST_SNAPSHOTS = 3

/** How many search results the list shows. */
private const val MAX_MATCHES = 20

/**
 * Settings › Updates: the installed build, the latest stable release and, with the snapshot
 * switch on, the newest builds of main plus a fuzzy search over all of them. Installing downloads
 * the APK from GitHub, checks it against the release's SHA256SUMS and hands it to Android.
 */
@Composable
fun UpdatesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val build = remember(context) { Updater.installedBuild(context) }
    val snapshotsOn = AppSettings.snapshotUpdates.value
    var older by remember { mutableStateOf<Release?>(null) }
    LaunchedEffect(Unit) { Updater.checkIfNeeded(snapshotsOn) }
    val openPage: (Release) -> Unit = { release ->
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl.ifEmpty { GithubReleases.RELEASES_PAGE })))
    }
    val rowActions = ReleaseRowActions(
        install = { Updater.install(context, it) },
        explainOlder = { older = it },
        openPage = openPage,
    )

    // Asks GitHub again for the stable release and, with snapshots on, the newest builds.
    val refreshing = Updater.checking || Updater.loadingPage
    val refresh = { Updater.check(snapshotsOn) }
    PageScaffold(
        "Updates",
        onBack = onBack,
        actions = {
            if (refreshing) {
                Spinner(Modifier.padding(end = 16.dp).testTag("updates-refreshing"), size = 22.dp)
            } else {
                IconButton(onClick = refresh, modifier = Modifier.testTag("updates-refresh")) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Check for updates")
                }
            }
        },
    ) { padding ->
        Refreshable(refreshing, refresh, Modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionLabel("This build")
            CardGroup(footer = if (build.fromSource) "Built from source: a release installs over it only if it is signed with the same key." else null) {
                ListRow("Version", subtitle = build.versionName, subtitleMono = true)
                RowDivider()
                ListRow("Build number", value = build.versionCode.toString())
            }

            Updater.install?.let { state -> InstallCard(state) }

            SectionLabel("Stable") {
                if (Updater.checking) Spinner() else TextAction("Check now", { Updater.check(snapshotsOn) })
            }
            CardGroup {
                val stable = Updater.stable
                when {
                    Updater.checkError != null -> ListRow("Could not check", subtitle = Updater.checkError)
                    stable != null -> ReleaseRow(stable, build, rowActions)
                    Updater.stableChecked -> ListRow(
                        "No stable release yet",
                        icon = Icons.Outlined.NewReleases,
                        subtitle = "Turn on snapshots below to install a build of main.",
                    )
                    else -> ListRow("Checking GitHub…", trailing = { Spinner() })
                }
            }

            SectionLabel("Unstable")
            CardGroup(footer = "Snapshots are built from every push to main and are not tested by hand.") {
                SwitchRow(
                    "Snapshots",
                    checked = snapshotsOn,
                    onCheckedChange = { on ->
                        AppSettings.snapshotUpdates.value = on
                        if (on) Updater.checkIfNeeded(true)
                    },
                    icon = Icons.Outlined.Science,
                    subtitle = "List unreleased builds to install",
                )
            }
            if (snapshotsOn) SnapshotList(build, rowActions)
            Spacer(Modifier.height(32.dp))
        }
        }
    }

    older?.let { release ->
        MottyDialog(
            title = "Older than this build",
            onDismissRequest = { older = null },
            confirm = DialogAction("Open on GitHub") {
                older = null
                openPage(release)
            },
            dismiss = DialogAction("Close") { older = null },
        ) {
            DialogText(
                "Android does not install an older build over a newer one (build ${release.effectiveVersionCode} is older than " +
                    "${build.versionCode}). To go back, uninstall motty, which deletes its hosts, SSH keys and settings, " +
                    "then install this build's APK from its GitHub page.",
            )
        }
    }
}

private class ReleaseRowActions(
    val install: (Release) -> Unit,
    val explainOlder: (Release) -> Unit,
    val openPage: (Release) -> Unit,
)

@Composable
private fun SnapshotList(build: InstalledBuild, actions: ReleaseRowActions) {
    val query = Updater.query
    FilledField(
        value = query,
        onValueChange = Updater::search,
        placeholder = "Search tag, date or commit",
        leading = Icons.Outlined.Search,
        trailing = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { Updater.search("") }) { Icon(Icons.Outlined.Close, contentDescription = "Clear search") }
            }
        } else {
            null
        },
        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp).testTag("update-search"),
    )
    val shown = if (query.isBlank()) Updater.snapshots.take(NEWEST_SNAPSHOTS) else Updater.matches().take(MAX_MATCHES)
    CardGroup(footer = snapshotFooter(query, shown.isEmpty())) {
        shown.forEachIndexed { index, release ->
            if (index > 0) RowDivider()
            ReleaseRow(release, build, actions)
        }
        when {
            Updater.listError != null -> ListRow("Could not load snapshots", subtitle = Updater.listError)
            shown.isNotEmpty() -> Unit
            Updater.loadingPage || Updater.searchingOlder -> ListRow(
                if (query.isBlank()) "Loading snapshots…" else "Searching older builds…",
                subtitle = "${Updater.snapshots.size} loaded",
                trailing = { Spinner() },
            )
            query.isNotBlank() -> ListRow("No build matches “$query”", subtitle = "Searched all ${Updater.snapshots.size} snapshots.")
            else -> ListRow("No snapshots yet")
        }
    }
}

private fun snapshotFooter(query: String, empty: Boolean): String? = when {
    empty -> null
    query.isBlank() -> "The $NEWEST_SNAPSHOTS newest. Search finds older ones, by tag, date (2026-12-31) or commit."
    else -> "Best matches first."
}

/** One release: what it is, when it was published, and what installing it would do. */
@Composable
private fun ReleaseRow(release: Release, build: InstalledBuild, actions: ReleaseRowActions) {
    val relation = release.relationTo(build)
    val state = Updater.install?.takeIf { it.tag == release.tag }
    val title = if (release.stable) release.tag else release.sha?.let { "main · $it" } ?: release.tag
    ListRow(
        title,
        subtitle = "${release.dateText()} · ${release.tag}",
        subtitleMono = true,
        onClick = { actions.openPage(release) },
        trailing = {
            when {
                relation == Relation.INSTALLED -> Badge("Installed")
                state is InstallState.Downloading -> Badge("${state.percent} %", color = MottyColors.textSecondary, container = MottyColors.high)
                state is InstallState.Installing -> Spinner(size = 16.dp)
                relation == Relation.NEWER -> SmallButton("Install", { actions.install(release) }, enabled = !Updater.installing)
                relation == Relation.OLDER -> SmallButton("Older", { actions.explainOlder(release) }, contentColor = MottyColors.textSecondary)
                else -> Badge("No checksums", color = MottyColors.textSecondary, container = MottyColors.high)
            }
        },
        modifier = Modifier.testTag("release-${release.tag}"),
    )
}

/** Progress or the outcome of the last install, with the way out of a missing permission. */
@Composable
private fun InstallCard(state: InstallState) {
    val context = LocalContext.current
    SectionLabel("Install") {
        if (!Updater.installing) TextAction("Dismiss", Updater::dismissInstall)
    }
    CardGroup {
        when (state) {
            is InstallState.Downloading -> ListRow(
                "Downloading ${state.tag}",
                subtitle = if (state.total > 0) "${state.read / 1_000_000} of ${state.total / 1_000_000} MB, checked against SHA256SUMS" else null,
                trailing = { Spinner(size = 16.dp) },
            )
            is InstallState.Installing -> ListRow("Waiting for Android's installer", subtitle = "Confirm the update in the dialog Android shows.")
            is InstallState.NeedsPermission -> ListRow(
                "Allow motty to install updates",
                subtitle = "Android asks once: turn on \"Allow from this source\" for motty, then come back here.",
                onClick = { context.startActivity(ApkInstaller.unknownSourcesSettings(context)) },
            )
            is InstallState.Failed -> ListRow("Could not install ${state.tag}", subtitle = state.message, titleColor = MottyColors.destructive)
            is InstallState.Finished -> ListRow("Installed ${state.tag}", subtitle = "Restart motty if it is still open.")
        }
    }
}
