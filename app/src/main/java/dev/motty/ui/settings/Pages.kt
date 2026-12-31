package dev.motty.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.vector.ImageVector
import dev.motty.nav.Route
import dev.motty.nav.Status

/** Settings pages that are built from data: every value here is a sample kept in memory. */
enum class Page(val title: String, val moshi: String, val status: Status = Status.PREVIEW) {
    NETWORKS("Networks", "Settings › Networks"),
    SETUP_GUIDE("Setup guide", "Settings › Setup Guide"),
    NOTIFICATIONS("Notifications", "Settings › Notifications", Status.PARTLY),
    SIDEBAR("Sidebar", "Settings › Agents › Sidebar"),
    CHAT_VIEW("Chat View", "Settings › Chat View"),
    CHIEF("Chief", "Settings › Chief"),
    VOICE("Voice", "Settings › Voice"),
    GESTURES("Gestures", "Settings › Gestures"),
    RUNES("Runes", "Settings › Runes"),
    HARDWARE_KEYBOARD("External keyboard", "Settings › Input › External Keyboard"),
    ADVANCED("Advanced", "Settings › Advanced"),
    THEME("Theme", "Settings › Theme"),
    FONTS("Fonts & size", "Settings › Fonts & Size"),
    SUPPORT("Support", "Settings › Help › Support"),
    WHATS_NEW("What's new", "Settings › Help › What's New"),
    PREVIEW_FEATURES("Preview features", "motty only: what is still sample data", Status.REAL),
    HOST_AGENTS("Agents", "Host › Agents"),
    HOST_OPTIONS("Options", "Host › Options"),
    HOST_DOCTOR("Doctor", "Host › Doctor"),
    HOST_PAIRING("Pair this phone", "Host pairing / Troubleshoot"),
}

/** What a row of a data-driven page can do outside the page. */
interface PageActions {
    fun open(route: Route)

    fun openPush()

    fun openAbout()

    fun toast(text: String)
}

sealed interface PageRow {
    data class Toggle(val key: String, val label: String, val default: Boolean, val icon: ImageVector? = null, val hint: String? = null) : PageRow

    data class Choice(val key: String, val label: String, val options: List<String>, val default: Int = 0, val icon: ImageVector? = null) : PageRow

    /** Opens something; [real] rows lead to working screens and carry no Preview tag. */
    data class Nav(
        val label: String,
        val value: String? = null,
        val icon: ImageVector? = null,
        val real: Boolean = false,
        val open: (PageActions) -> Unit,
    ) : PageRow

    data class Info(val label: String, val value: String, val icon: ImageVector? = null) : PageRow

    data class Action(val label: String, val icon: ImageVector? = null, val destructive: Boolean = false, val run: (PageActions) -> Unit) : PageRow

    /** A shell snippet with a copy button. */
    data class Code(val lines: List<String>) : PageRow

    data class Paragraph(val text: String) : PageRow
}

data class PageSection(val title: String?, val rows: List<PageRow>, val footer: String? = null)

private val hostPages = setOf(Page.HOST_AGENTS, Page.HOST_OPTIONS, Page.HOST_DOCTOR, Page.HOST_PAIRING)

/** Values of the sample settings, kept for the life of the process. */
object PreviewSettings {
    val values = mutableStateMapOf<String, Any>()
}

private fun preview(what: String): (PageActions) -> Unit = { it.toast("Preview: $what") }

fun pageSections(page: Page): List<PageSection> = when (page) {
    Page.NETWORKS -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Paragraph("Reach hosts through a private network that runs inside motty, without a VPN app."),
                PageRow.Info("tailnet-home", "Signed out", Icons.Filled.Router),
                PageRow.Action("Add network", Icons.Filled.Add, run = preview("add a Tailscale or Headscale network")),
            ),
            footer = "Networks apply to this phone only.",
        ),
    )
    Page.SETUP_GUIDE -> listOf(
        PageSection(
            "Install",
            listOf(
                PageRow.Paragraph(
                    "Install motty-host on every computer where your agents run. It reports agents to the inbox, " +
                        "wakes this phone through push and will power Chat View, the diff view and the web preview.",
                ),
                PageRow.Code(listOf("go install github.com/fheinrich03/motty/host@latest", "motty-host install", "motty-host pair <token>")),
                PageRow.Paragraph("Then reconnect to that computer. A green dot next to it means motty-host is running."),
            ),
        ),
        PageSection(
            "Pairing token",
            listOf(
                PageRow.Info("Token", "mt_4f2c…9a1e"),
                PageRow.Action("Rotate token", Icons.Filled.Refresh, run = preview("issue a new pairing token")),
            ),
        ),
        PageSection(
            "In the terminal",
            listOf(
                PageRow.Toggle("setup.webPreview", "Use web preview", true),
                PageRow.Toggle("setup.diffView", "Use diff view", true),
                PageRow.Toggle("setup.hideHookOnly", "Hide motty-host-only buttons", false, hint = "Hides Diff and Preview on hosts without motty-host"),
            ),
        ),
    )
    Page.NOTIFICATIONS -> listOf(
        PageSection(
            "Push",
            listOf(
                PageRow.Nav("Agent push per host", "ntfy / UnifiedPush", Icons.Filled.Notifications, real = true) { it.openPush() },
            ),
            footer = "Works today: motty-host wakes this phone, motty fetches the event over SSH.",
        ),
        PageSection(
            "While motty is open",
            listOf(PageRow.Choice("notif.alerts", "Alerts", listOf("Alert", "Quiet", "Off"))),
            footer = "Quiet shows a short message at the top instead of a notification.",
        ),
        PageSection(
            "When I tap an update",
            listOf(PageRow.Choice("notif.tapOpens", "Open in", listOf("Details first", "Straight to session", "Smart", "Home"), default = 2)),
            footer = "Applies to notifications and the inbox.",
        ),
        PageSection(
            "Developer",
            listOf(PageRow.Action("Webhook & token", Icons.Filled.ContentCopy, run = preview("show the push endpoint and test it"))),
        ),
    )
    Page.SIDEBAR -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Toggle("sidebar.flatten", "Flatten panes", false),
                PageRow.Choice("sidebar.sortAgents", "Sort agents", listOf("Status", "Recent", "Name"), icon = Icons.AutoMirrored.Filled.Sort),
                PageRow.Choice("sidebar.sortSpaces", "Sort spaces", listOf("Recent", "Name")),
                PageRow.Toggle("sidebar.tabNames", "Use tab names", false),
                PageRow.Toggle("sidebar.details", "Show agent details", true),
                PageRow.Toggle("sidebar.contextUsed", "Show context as used", true),
                PageRow.Toggle("sidebar.openByDefault", "Open by default", false, Icons.AutoMirrored.Filled.ViewSidebar, "On wide screens"),
            ),
        ),
    )
    Page.CHAT_VIEW -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Toggle("chat.showAsChat", "Show as Chat", false, Icons.AutoMirrored.Filled.Chat, "Tapping an agent opens Chat View instead of the terminal"),
                PageRow.Toggle("chat.expandThinking", "Expand thinking", false, Icons.Filled.Psychology),
                PageRow.Choice("chat.toolCalls", "Tool calls", listOf("Show all", "Hide successful", "Hide all")),
            ),
        ),
    )
    Page.CHIEF -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Paragraph("A Chief is one agent you talk to about all the others. It sees every host's agents and can ask you to approve their steps."),
                PageRow.Choice("chief.runsOn", "Chief runs on", listOf("devbox", "mini")),
                PageRow.Toggle("chief.useDevbox", "Chief can use devbox", true),
                PageRow.Toggle("chief.useMini", "Chief can use mini", false),
            ),
        ),
    )
    Page.VOICE -> listOf(
        PageSection(
            "Dictation",
            listOf(
                PageRow.Action("Test transcription", Icons.Filled.Mic, run = preview("record and transcribe a short sample")),
                PageRow.Toggle("voice.autoSend", "Auto send", false, hint = "Press Enter after the transcript"),
                PageRow.Choice("voice.engine", "Speech engine", listOf("On device", "Whisper (download)", "Android speech services")),
                PageRow.Choice("voice.language", "Language", listOf("Automatic", "English", "Deutsch")),
                PageRow.Nav("Word replacements", "2", open = preview("edit heard-as / replace-with pairs")),
            ),
        ),
        PageSection(
            "Read aloud",
            listOf(
                PageRow.Action("Test read aloud", Icons.AutoMirrored.Filled.VolumeUp, run = preview("read the last reply aloud")),
                PageRow.Choice("voice.tts", "Voice", listOf("On this phone", "Custom endpoint")),
            ),
        ),
        PageSection(
            "Input",
            listOf(
                PageRow.Toggle("voice.composer", "Use composer", true, hint = "Collect text, voice and images, then send them as one message"),
                PageRow.Toggle("voice.sendEnter", "Send presses Enter", true),
            ),
        ),
    )
    Page.GESTURES -> listOf(
        PageSection(
            "Terminal",
            listOf(
                PageRow.Choice("gest.tap", "Tap", listOf("No action", "Focus terminal", "Send Escape")),
                PageRow.Choice("gest.doubleTap", "Double tap", listOf("Paste", "Open sidebar", "Draw rune", "No action")),
                PageRow.Choice("gest.swipe", "Swipe", listOf("Switch tmux window", "Open sidebar", "No action")),
                PageRow.Choice("gest.twoFinger", "Two-finger swipe", listOf("Switch pane", "No action")),
                PageRow.Choice("gest.pinch", "Pinch", listOf("Font size", "Pane zoom")),
            ),
        ),
        PageSection(
            "Toolbar swipes",
            listOf(
                PageRow.Choice("gest.toolbarUp", "Swipe up", listOf("Minimize", "Open sidebar", "No action")),
                PageRow.Choice("gest.toolbarDown", "Swipe down", listOf("Hide keyboard", "No action")),
            ),
        ),
        PageSection(
            "Hardware",
            listOf(
                PageRow.Nav("Volume keys", "In Toolbar & shortcuts", Icons.Filled.Vibration, real = true) { it.open(Route.Toolbar) },
            ),
        ),
        PageSection(null, listOf(PageRow.Action("Reset to defaults", Icons.Filled.Refresh, run = preview("reset every gesture")))),
    )
    Page.RUNES -> listOf(
        PageSection(
            "Start drawing",
            listOf(
                PageRow.Paragraph("Draw a stroke anywhere on the terminal to send a key or a shortcut."),
                PageRow.Choice("runes.trigger", "Trigger", listOf("Triple tap", "Volume down", "Off"), icon = Icons.Filled.TouchApp),
            ),
        ),
        PageSection(
            "Runes",
            listOf(
                PageRow.Info("Diagonal ↘", "Send Enter", Icons.Filled.Draw),
                PageRow.Info("Line →", "Send Tab", Icons.Filled.Draw),
                PageRow.Info("C", "Ctrl-C", Icons.Filled.Draw),
                PageRow.Action("Add rune", Icons.Filled.Add, run = preview("teach a new rune with three samples")),
                PageRow.Action("Restore starter runes", Icons.Filled.Refresh, run = preview("restore the starter runes")),
            ),
        ),
    )
    Page.HARDWARE_KEYBOARD -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Toggle("hw.autoHide", "Auto-hide toolbar", true, Icons.Filled.Keyboard),
                PageRow.Toggle("hw.altMeta", "Alt as Meta", true),
                PageRow.Info("Ctrl Shift K", "Show shortcuts"),
                PageRow.Info("Ctrl Shift 1–9", "Switch session"),
                PageRow.Info("Ctrl Shift J", "Chat View"),
            ),
        ),
    )
    Page.ADVANCED -> listOf(
        PageSection(
            "Connection",
            listOf(
                PageRow.Toggle("adv.keepAlive", "Keep alive in background", true, hint = "Works today through the session notification"),
                PageRow.Toggle("adv.moshProbe", "Mosh wake probe", true),
                PageRow.Toggle("adv.reopen", "Reopen terminal on start", true, hint = "motty already re-attaches the last tmux session"),
            ),
        ),
        PageSection(
            "Environment",
            listOf(PageRow.Toggle("adv.exportEnv", "Export MOTTY_CLIENT=1", false, Icons.Filled.Terminal)),
        ),
        PageSection(
            "Recent directories",
            listOf(PageRow.Toggle("adv.detectRecent", "Detect on connect", true), PageRow.Action("Clear", run = preview("forget recent directories"))),
        ),
        PageSection(
            "Cursor",
            listOf(PageRow.Choice("adv.cursor", "Style", listOf("Block", "Underline", "Bar")), PageRow.Toggle("adv.blink", "Blink", true)),
        ),
    )
    Page.THEME -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Toggle("theme.followSystem", "Follow system", true),
                PageRow.Choice("theme.dark", "Dark theme", listOf("motty", "Dracula", "Nord", "Gruvbox", "Solarized Dark"), icon = Icons.Filled.DarkMode),
                PageRow.Choice("theme.light", "Light theme", listOf("motty Light", "Solarized Light", "GitHub Light"), icon = Icons.Filled.LightMode),
                PageRow.Action("Import theme", Icons.Filled.QrCodeScanner, run = preview("import a theme from a QR code or file")),
            ),
        ),
    )
    Page.FONTS -> listOf(
        PageSection(
            "Terminal text",
            listOf(
                PageRow.Choice("font.terminal", "Font", listOf("JetBrains Mono", "Iosevka", "DejaVu Sans Mono"), icon = Icons.Filled.FontDownload),
                PageRow.Choice("font.terminalSize", "Size", listOf("12", "13", "14", "16"), default = 2),
            ),
        ),
        PageSection("Chat View text", listOf(PageRow.Choice("font.chatSize", "Size", listOf("14", "15", "16", "18"), default = 2))),
        PageSection(null, listOf(PageRow.Action("Import font…", Icons.Filled.Add, run = preview("import a TTF or OTF file")))),
    )
    Page.SUPPORT -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Paragraph("Report a bug with logs attached. Nothing is sent until you choose where."),
                PageRow.Toggle("support.connLog", "Connection log", true),
                PageRow.Toggle("support.keyLog", "Keyboard log", false),
                PageRow.Action("Open an issue on GitHub", Icons.Filled.BugReport, run = preview("open a prefilled GitHub issue")),
                PageRow.Action("Copy diagnostic info", Icons.Filled.ContentCopy, run = preview("copy version and device info")),
            ),
        ),
    )
    Page.WHATS_NEW -> listOf(
        PageSection(
            "This build",
            listOf(
                PageRow.Paragraph("Home shows your agents: Inbox by what needs you, Spaces by host and workspace."),
                PageRow.Paragraph(
                    "The inbox lists the real agents on your hosts from motty-host; allow or deny Claude Code's prompts and reply from the phone.",
                ),
                PageRow.Paragraph("The terminal opens like a sheet with a floating key bar; drag the header down to minimize."),
                PageRow.Paragraph("Settings are grouped like Moshi's: connections, terminal, agents, input, security, general, help."),
                PageRow.Paragraph("Chat View is real for Claude Code: open it from the terminal's key bar to read the session as messages and tool cards, approve, and send prompts."),
            ),
        ),
    )
    Page.PREVIEW_FEATURES -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Paragraph(
                    "These parts of motty show sample data until motty-host reports real agents. They carry a small grey dot next to their title.",
                ),
            ),
        ),
        PageSection(
            "Screens",
            listOf(
                PageRow.Info("Spaces on Home", "Sample"),
                PageRow.Info("Chat View of sample agents (Spaces), Codex and OpenCode", "Sample"),
                PageRow.Info("Chat View attachments and dictation", "Sample"),
                PageRow.Nav("Chief") { it.open(Route.Chief) },
                PageRow.Nav("Code panel") { it.open(Route.Code()) },
                PageRow.Nav("Web preview") { it.open(Route.Browser("vite")) },
            ),
        ),
        PageSection(
            "Sheets",
            listOf(
                PageRow.Info("Agent menu: mute, Chief, rename, hand off, move, close", "Sample"),
                PageRow.Info("Usage, cost and servers", "Sample"),
                PageRow.Info("Devices and web servers", "Sample"),
                PageRow.Info("Terminal history and dictation", "Sample"),
                PageRow.Info("Session picker: Recent folders", "Sample"),
            ),
        ),
        PageSection(
            "Settings pages",
            Page.entries.filter { it.status != Status.REAL && it !in hostPages }.map { page ->
                PageRow.Nav(page.title, if (page.status == Status.PARTLY) "Partly real" else null) { it.open(Route.SettingsPage(page)) }
            },
        ),
    )
    Page.HOST_AGENTS -> listOf(
        PageSection(
            "Hooked agents",
            listOf(
                PageRow.Toggle("hostAgents.claude", "Claude Code", true),
                PageRow.Toggle("hostAgents.codex", "Codex", true),
                PageRow.Toggle("hostAgents.opencode", "OpenCode", false),
            ),
            footer = "motty-host installs a hook for each agent so the inbox knows what it is doing.",
        ),
    )
    Page.HOST_OPTIONS -> listOf(
        PageSection(
            "Features",
            listOf(
                PageRow.Toggle("hostOpt.usage", "Collect usage", true, Icons.Filled.WorkspacePremium),
                PageRow.Toggle("hostOpt.visuals", "Inline visuals", false),
                PageRow.Toggle("hostOpt.preview", "Detect web servers", true),
            ),
        ),
        PageSection("Security", listOf(PageRow.Toggle("hostOpt.e2ee", "End-to-end encryption", true, Icons.Filled.Lock))),
    )
    Page.HOST_DOCTOR -> listOf(
        PageSection(
            "Checks",
            listOf(
                PageRow.Info("motty-host", "0.1.0 · running", Icons.Filled.Science),
                PageRow.Info("tmux", "3.5a"),
                PageRow.Info("Push endpoint", "reachable"),
                PageRow.Info("Agent hooks", "2 of 3 installed"),
                PageRow.Action("Run again", Icons.Filled.Refresh, run = preview("run the checks on the host")),
            ),
        ),
    )
    Page.HOST_PAIRING -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Paragraph("This phone isn't paired with the host yet, so the inbox can't show its agents."),
                PageRow.Action("Pair with this phone", Icons.Filled.AccountTree, run = preview("pair over SSH with motty-host")),
                PageRow.Action("Check again", Icons.Filled.Refresh, run = preview("check the host again")),
                PageRow.Nav("Open the setup guide", real = false) { it.open(Route.SettingsPage(Page.SETUP_GUIDE)) },
            ),
        ),
    )
}
