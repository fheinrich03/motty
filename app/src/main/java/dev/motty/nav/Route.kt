package dev.motty.nav

import dev.motty.data.Host
import dev.motty.features.chat.ChatTarget
import dev.motty.theme.ThemeSlot
import dev.motty.ui.settings.Page

/** How much of a screen works today; anything but [REAL] shows a "Preview" tag. */
enum class Status { REAL, PARTLY, PREVIEW }

enum class CodeTab(val label: String) { BROWSE("Browse"), CHANGES("Changes"), HISTORY("History"), BRANCHES("Branches") }

/**
 * Every full-screen destination of the app, with the Moshi screen it mirrors and how much of it
 * is real. The screen map in the plan note and the navigation smoke test are built from this.
 */
sealed class Route(val title: String, val moshi: String, val status: Status) {
    data object Home : Route("Home", "Start: Agent-focused (Inbox / Spaces) or Terminal-focused", Status.PARTLY)

    data object Terminal : Route("Terminal", "Terminal screen", Status.REAL)

    data object Inbox : Route("Inbox", "Inbox (from the Terminal-focused Home)", Status.REAL)

    /** An agent's Chat View: real for a Claude Code [target] on a host, a sample for [agentId] otherwise. */
    data class Chat(val agentId: String, val target: ChatTarget? = null) :
        Route("Chat View", "Chat View", if (target != null) Status.PARTLY else Status.PREVIEW)

    data object Chief : Route("Chief", "Chief screen", Status.PREVIEW)

    data class Code(val tab: CodeTab = CodeTab.CHANGES) : Route("Code", "Diff viewer and Files (code panel)", Status.PREVIEW)

    data class DiffFile(val path: String) : Route("Diff", "Diff file view", Status.PREVIEW)

    data class FileSource(val path: String) : Route("File", "Files source view", Status.PREVIEW)

    data class Browser(val serverId: String) : Route("Web preview", "Browser preview", Status.PREVIEW)

    data object Settings : Route("Settings", "Settings", Status.PARTLY)

    data object Hosts : Route("Hosts", "Settings › Hosts", Status.REAL)

    data class HostPage(val hostId: String) : Route("Host", "Host page", Status.PARTLY)

    data class EditHost(val host: Host?) : Route(if (host == null) "New host" else "Edit host", "New Host form", Status.REAL)

    /** Add a host from the QR code `motty-host pair` shows. */
    data object PairHost : Route("Pair with a QR code", "New Host › Easy Pair (QR code)", Status.REAL)

    data object Keys : Route("SSH keys", "Settings › SSH Keys", Status.REAL)

    data object Toolbar : Route("Toolbar & shortcuts", "Settings › Toolbar / Shortcuts", Status.REAL)

    data object HomeSettings : Route("Home", "Settings › General › Start", Status.PARTLY)

    /** Install stable releases and, if wanted, snapshots from GitHub. */
    data object Updates : Route("Updates", "motty only: in-app updates from GitHub releases", Status.REAL)

    /** Move settings, hosts, trusted host keys and SSH keys to another device in one encrypted file. */
    data object Transfer : Route("Export & import", "motty only: encrypted export instead of sync", Status.REAL)

    /** Pick the theme of [slot] from the built-in, downloaded and online themes. */
    data class ThemePicker(val slot: ThemeSlot) : Route(
        when (slot) {
            ThemeSlot.SINGLE -> "Theme"
            ThemeSlot.DARK -> "Dark theme"
            ThemeSlot.LIGHT -> "Light theme"
        },
        "Settings › Theme",
        Status.REAL,
    )

    data class SettingsPage(val page: Page) : Route(page.title, page.moshi, page.status)

    companion object {
        /** One instance of every destination, with sample arguments, for tests and the screen map. */
        fun samples(sampleAgent: String, sampleHost: Host?): List<Route> = buildList {
            add(Home)
            add(Inbox)
            add(Chat(sampleAgent))
            add(Chief)
            CodeTab.entries.forEach { add(Code(it)) }
            add(DiffFile("app/src/main/java/dev/motty/ui/SettingsScreen.kt"))
            add(FileSource("README.md"))
            add(Browser("vite"))
            add(Settings)
            add(Hosts)
            add(EditHost(null))
            add(PairHost)
            sampleHost?.let {
                add(HostPage(it.id))
                add(EditHost(it))
            }
            add(Keys)
            add(Toolbar)
            add(HomeSettings)
            add(Updates)
            add(Transfer)
            ThemeSlot.entries.forEach { add(ThemePicker(it)) }
            Page.entries.forEach { add(SettingsPage(it)) }
        }
    }
}
