package dev.motty.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.filled.Palette
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import dev.motty.data.AppSettings
import dev.motty.data.BoolSetting
import dev.motty.data.ChoiceSetting
import dev.motty.features.Features
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.nav.Status
import dev.motty.theme.ThemeSlot
import dev.motty.theme.Themes
import dev.motty.ui.design.AccentSwitch
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.NOT_ACTIVE
import dev.motty.ui.design.PARTLY_ACTIVE
import dev.motty.ui.voice.SpeechModelRow
import dev.motty.ui.voice.TestTranscriptionRow

/**
 * Settings pages that are built from data. A row bound to an [AppSettings] value or a working
 * screen is active; every other row has no effect yet and carries the "Not active yet" label.
 * [status] follows from the rows, so Settings › Preview features always matches them.
 */
enum class Page(val title: String, val moshi: String) {
    SETUP_PUSH("Agent setup & push", "Settings › Setup Guide and Notifications"),
    CHAT_VIEW("Chat View", "Settings › Chat View and Agents › Sidebar"),
    CHIEF("Chief", "Settings › Chief"),
    INPUT("Keys, gestures & voice", "Settings › Gestures, Voice and External Keyboard"),
    TERMINAL("Terminal", "Settings › Advanced and Security"),
    APPEARANCE("Appearance", "Settings › Theme, Fonts & Size"),
    HELP("Help & about", "Settings › Help: Documentation, Support, What's New"),
    PREVIEW_FEATURES("Preview features", "motty only: what is sample data or not active yet"),
    HOST_AGENTS("Agents", "Host › Agents"),
    HOST_OPTIONS("Options", "Host › Options"),
    HOST_DOCTOR("Doctor", "Host › Doctor"),
    HOST_PAIRING("Pair this phone", "Host pairing / Troubleshoot"),
    ;

    /** REAL if every entry works, PREVIEW if none does, PARTLY in between. */
    val status: Status get() = statusOf(pageSections(this))
}

/** What a row of a data-driven page can do outside the page. */
interface PageActions {
    fun open(route: Route)

    fun openSheet(sheet: Sheet)

    fun openPush()

    fun openAbout()

    fun openUrl(url: String)

    /** Puts version and device details on the clipboard, for a bug report. */
    fun copyDiagnostics()

    fun toast(text: String)
}

sealed interface PageRow {
    /** False for an entry without effect yet; it shows the "Not active yet" label. */
    val active: Boolean

    /** A switch bound to [setting]; without one it is disabled and shows [shown]. */
    data class Toggle(
        val label: String,
        val setting: BoolSetting? = null,
        val icon: ImageVector? = null,
        val hint: String? = null,
        val shown: Boolean = false,
    ) : PageRow {
        override val active: Boolean get() = setting != null
    }

    /** A choice bound to [setting]; without one it is disabled and shows option [shown] of [options]. */
    data class Choice(
        val label: String,
        val setting: ChoiceSetting? = null,
        val options: List<String> = setting?.options.orEmpty(),
        val shown: Int = 0,
        val icon: ImageVector? = null,
    ) : PageRow {
        override val active: Boolean get() = setting != null
    }

    data class Nav(
        val label: String,
        val value: String? = null,
        val icon: ImageVector? = null,
        override val active: Boolean = false,
        val open: (PageActions) -> Unit,
    ) : PageRow

    data class Info(val label: String, val value: String, val icon: ImageVector? = null) : PageRow {
        override val active: Boolean get() = true
    }

    data class Action(
        val label: String,
        val icon: ImageVector? = null,
        val destructive: Boolean = false,
        override val active: Boolean = false,
        val run: (PageActions) -> Unit,
    ) : PageRow

    /** A shell snippet with a copy button. */
    data class Code(val lines: List<String>) : PageRow {
        override val active: Boolean get() = true
    }

    data class Paragraph(val text: String) : PageRow {
        override val active: Boolean get() = true
    }

    /** A row with its own composable, for state the other rows cannot show, such as a download. */
    class Slot(val content: @Composable () -> Unit) : PageRow {
        override val active: Boolean get() = true
    }
}

data class PageSection(val title: String?, val rows: List<PageRow>, val footer: String? = null)

/** Only controls count: text, snippets and plain information work by definition. */
private fun statusOf(sections: List<PageSection>): Status {
    val controls = sections.flatMap { it.rows }.filter { it is PageRow.Toggle || it is PageRow.Choice || it is PageRow.Nav || it is PageRow.Action }
    return when {
        controls.all { it.active } -> Status.REAL
        controls.none { it.active } -> Status.PREVIEW
        else -> Status.PARTLY
    }
}

/** The tap on an entry without effect: a toast that says what it will do. */
private fun notActive(what: String): (PageActions) -> Unit = { it.toast("$NOT_ACTIVE: $what") }

private const val REPO_URL = "https://github.com/fheinrich03/motty"

fun pageSections(page: Page): List<PageSection> = when (page) {
    Page.SETUP_PUSH -> listOf(
        PageSection(
            "Install motty-host",
            listOf(
                PageRow.Paragraph(
                    "Install motty-host on every computer where your agents run. It reports agents to the inbox, " +
                        "wakes this phone through push and powers Chat View for Claude Code. It needs Go 1.26 or later.",
                ),
                PageRow.Code(
                    listOf(
                        "git clone $REPO_URL",
                        "cd motty/host",
                        "CGO_ENABLED=0 go build -trimpath -o ~/.local/bin/motty-host .",
                        "motty-host install",
                    ),
                ),
                PageRow.Paragraph(
                    "Then add the computer as a host with a key login and connect once. Enable push for it to pair: " +
                        "motty registers a push endpoint and runs motty-host pair over SSH. Restart running agents so they load the hooks.",
                ),
            ),
        ),
        PageSection(
            "Push",
            listOf(
                PageRow.Nav("Agent push per host", "ntfy / UnifiedPush", Icons.Filled.Notifications, active = true) { it.openPush() },
                PageRow.Choice("While motty is open", options = listOf("Alert", "Quiet", "Off")),
                PageRow.Action("Webhook & token", Icons.Filled.ContentCopy, run = notActive("show the push endpoint and test it")),
            ),
            footer = "motty-host wakes this phone, motty fetches the event over SSH. What a tap on an agent opens is set under Home.",
        ),
        PageSection(
            "In the terminal",
            listOf(
                PageRow.Toggle("Use web preview", shown = true),
                PageRow.Toggle("Use diff view", shown = true),
                PageRow.Toggle("Hide motty-host-only buttons", hint = "Hides Diff and Preview on hosts without motty-host"),
            ),
        ),
    )
    Page.CHAT_VIEW -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Toggle(
                    "Show as Chat",
                    AppSettings.showAsChat,
                    Icons.AutoMirrored.Filled.Chat,
                    "Claude Code sessions open in Chat View instead of the terminal: a tapped agent and every terminal " +
                        "session running Claude Code. The Chat/Terminal toggle in the top bar switches one session.",
                ),
                PageRow.Toggle("Expand thinking", AppSettings.expandThinking, Icons.Filled.Psychology, "Show Claude's thinking blocks, opened"),
                PageRow.Choice("Tool calls", AppSettings.toolCalls),
            ),
            footer = "Chat View works for Claude Code in tmux and herdr sessions on hosts with motty-host.",
        ),
        PageSection(
            "Sidebar",
            listOf(
                PageRow.Toggle("Flatten panes"),
                PageRow.Choice("Sort agents", options = listOf("Status", "Recent", "Name"), icon = Icons.AutoMirrored.Filled.Sort),
                PageRow.Choice("Sort spaces", options = listOf("Recent", "Name")),
                PageRow.Toggle("Use tab names"),
                PageRow.Toggle("Show agent details", shown = true),
                PageRow.Toggle("Open by default", icon = Icons.AutoMirrored.Filled.ViewSidebar, hint = "On wide screens"),
            ),
        ),
    )
    Page.CHIEF -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Paragraph("A Chief is one agent you talk to about all the others. It sees every host's agents and can ask you to approve their steps."),
                PageRow.Action("Set up a Chief", Icons.Filled.WorkspacePremium, run = notActive("pick the host and agent for a Chief")),
            ),
        ),
    )
    Page.INPUT -> listOf(
        PageSection(
            "Keys",
            listOf(
                PageRow.Nav("Volume keys", "In Toolbar & shortcuts", Icons.Filled.Vibration, active = true) { it.open(Route.Toolbar) },
                PageRow.Toggle("Hide toolbar with an external keyboard", icon = Icons.Filled.Keyboard, shown = true),
                PageRow.Toggle("Alt as Meta", shown = true),
                PageRow.Action("Keyboard shortcuts", run = notActive("show shortcuts such as Ctrl Shift K")),
            ),
            footer = "An external keyboard already types into the terminal.",
        ),
        PageSection(
            "Gestures",
            listOf(
                PageRow.Choice("Tap", options = listOf("No action", "Focus terminal", "Send Escape")),
                PageRow.Choice("Double tap", options = listOf("Paste", "Open sidebar", "No action")),
                PageRow.Choice("Swipe", options = listOf("Switch tmux window", "Open sidebar", "No action")),
                PageRow.Choice("Two-finger swipe", options = listOf("Switch pane", "No action")),
                PageRow.Choice("Pinch", options = listOf("Font size", "Pane zoom")),
                PageRow.Choice("Swipe up on the toolbar", options = listOf("Minimize", "Open sidebar", "No action")),
                PageRow.Choice("Swipe down on the toolbar", options = listOf("Hide keyboard", "No action")),
            ),
            footer = "Today a swipe scrolls, a long press selects text and a tap focuses the terminal.",
        ),
        PageSection(
            "Voice",
            listOf(
                PageRow.Slot { SpeechModelRow() },
                PageRow.Choice("Dictation language", AppSettings.voiceLanguage, icon = Icons.Filled.Translate),
                PageRow.Slot { TestTranscriptionRow() },
                PageRow.Toggle("Auto send", AppSettings.voiceAutoSend, hint = "Press Enter after the transcript"),
                PageRow.Nav("Word replacements", open = notActive("edit heard-as / replace-with pairs")),
                PageRow.Action("Test read aloud", Icons.AutoMirrored.Filled.VolumeUp, run = notActive("read the last reply aloud")),
                PageRow.Choice("Read-aloud voice", options = listOf("On this phone", "Custom endpoint")),
                PageRow.Toggle("Use composer", hint = "Collect text, voice and images, then send them as one message", shown = true),
                PageRow.Toggle("Send presses Enter", shown = true),
            ),
            footer = "The microphone buttons in the terminal, Chat View and agent replies type what you say. " +
                "tinyasr recognizes it on this phone; Automatic tells English and German apart. Your voice never leaves the phone.",
        ),
    )
    Page.TERMINAL -> listOf(
        PageSection(
            "Connection",
            listOf(
                PageRow.Toggle(
                    "Reopen terminal on start",
                    AppSettings.reopenOnStart,
                    hint = "After motty was closed, attach the last tmux or herdr session again",
                ),
                PageRow.Toggle("Keep alive in background", hint = "Always on today, through the session notification", shown = true),
                PageRow.Toggle("Mosh wake probe", shown = true),
                PageRow.Toggle("Export MOTTY_CLIENT=1", icon = Icons.Filled.Terminal),
            ),
        ),
        PageSection(
            "Scrolling",
            listOf(PageRow.Choice("Scroll speed", AppSettings.scrollSpeed, icon = Icons.Filled.SwapVert)),
            footer = "At 1× the text follows the finger line by line. tmux and herdr scroll in steps of a few lines.",
        ),
        PageSection(
            "Cursor",
            listOf(PageRow.Choice("Style", options = listOf("Block", "Underline", "Bar")), PageRow.Toggle("Blink", shown = true)),
        ),
        PageSection(
            "Recent directories",
            listOf(PageRow.Toggle("Detect on connect", shown = true), PageRow.Action("Clear", run = notActive("forget recent directories"))),
        ),
        PageSection(
            "Security",
            listOf(
                PageRow.Toggle("Biometrics for keys", icon = Icons.Filled.Fingerprint),
                PageRow.Toggle("Biometrics on resume", icon = Icons.Filled.Lock),
            ),
            footer = "motty keeps SSH keys encrypted with the Android Keystore.",
        ),
    )
    Page.APPEARANCE -> listOf(
        PageSection(
            "Theme",
            themeRows(),
            footer = "The library has over 1300 themes, Catppuccin and Tokyo Night among them. A theme downloads when you pick it " +
                "and stays on the phone; offline, only downloaded themes are listed. It colours the terminal and the whole app.",
        ),
        PageSection(
            "Text",
            listOf(
                PageRow.Choice("Terminal text size", AppSettings.terminalTextSize, icon = Icons.Filled.FormatSize),
                PageRow.Choice("Chat View text size", AppSettings.chatTextSize, icon = Icons.Filled.FormatSize),
                PageRow.Choice("Terminal font", options = listOf("Monospace (system)", "JetBrains Mono", "Iosevka"), icon = Icons.Filled.FontDownload),
                PageRow.Action("Import font…", Icons.Filled.Add, run = notActive("import a TTF or OTF file")),
            ),
        ),
    )
    Page.HELP -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Nav("Documentation", icon = Icons.AutoMirrored.Filled.MenuBook, active = true) { it.openUrl("$REPO_URL#readme") },
                PageRow.Action("Open an issue on GitHub", Icons.Filled.BugReport, active = true) { it.openUrl("$REPO_URL/issues/new") },
                PageRow.Action("Copy diagnostic info", Icons.Filled.ContentCopy, active = true) { it.copyDiagnostics() },
                PageRow.Nav("Open-source licenses", icon = Icons.Filled.Gavel, active = true) { it.openAbout() },
            ),
            footer = "Nothing is sent from the app; paste the diagnostic info into the issue.",
        ),
        PageSection(
            "Logs",
            listOf(PageRow.Toggle("Connection log", shown = true), PageRow.Toggle("Keyboard log")),
        ),
        PageSection(
            "What's new in this build",
            listOf(
                PageRow.Paragraph("Settings are tidier: fewer sections, Appearance holds theme and text, Help holds everything about motty."),
                PageRow.Paragraph("Export & import moves settings, hosts, trusted host keys and SSH keys to another device in one encrypted file."),
                PageRow.Paragraph(
                    "Chat View for Claude Code: the Chat/Terminal toggle in the top bar switches a session between chat and terminal; " +
                        "Settings › Chat View › Show as Chat makes chat the default.",
                ),
                PageRow.Paragraph("The inbox, Spaces and the terminal sidebar show your hosts' real tmux and herdr sessions and agents."),
            ),
        ),
    )
    Page.PREVIEW_FEATURES -> previewFeatures()
    Page.HOST_AGENTS -> listOf(
        PageSection(
            "Hooked agents",
            listOf(
                PageRow.Paragraph("motty-host install sets up a hook for every agent whose config folder exists: Claude Code, Codex and OpenCode."),
                PageRow.Action("Choose agents from the phone", run = notActive("pick which agents motty-host hooks on this host")),
            ),
            footer = "Until then: motty-host install --agents claude,codex on the host.",
        ),
    )
    Page.HOST_OPTIONS -> listOf(
        PageSection(
            "Features",
            listOf(
                PageRow.Toggle("Collect usage", icon = Icons.Filled.WorkspacePremium),
                PageRow.Toggle("Inline visuals"),
                PageRow.Toggle("Detect web servers"),
            ),
        ),
        PageSection("Security", listOf(PageRow.Toggle("End-to-end encryption", icon = Icons.Filled.Lock))),
    )
    Page.HOST_DOCTOR -> listOf(
        PageSection(
            "Checks",
            listOf(
                PageRow.Paragraph("The doctor will check motty-host, tmux, the push endpoint and the agent hooks on the host."),
                PageRow.Action("Run checks", Icons.Filled.Science, run = notActive("run the checks on the host")),
            ),
            footer = "Until then: motty-host status on the host.",
        ),
    )
    Page.HOST_PAIRING -> listOf(
        PageSection(
            null,
            listOf(
                PageRow.Paragraph(
                    "motty pairs with motty-host when you enable push for a host: it registers a push endpoint and runs " +
                        "motty-host pair over SSH. The inbox needs a key login and a trusted host key.",
                ),
                PageRow.Nav("Set up push", icon = Icons.Filled.Notifications, active = true) { it.openPush() },
                PageRow.Nav("Open the setup guide", icon = Icons.Filled.Refresh, active = true) { it.open(Route.SettingsPage(Page.SETUP_PUSH)) },
            ),
        ),
    )
}

/** Follow system, and the themes to pick: one theme, or one for a dark and one for a light phone. */
private fun themeRows(): List<PageRow> {
    val followSystem = Themes.followSystem
    val pickers = if (followSystem) {
        listOf(ThemeSlot.DARK to Icons.Filled.DarkMode, ThemeSlot.LIGHT to Icons.Filled.LightMode)
    } else {
        listOf(ThemeSlot.SINGLE to Icons.Filled.Palette)
    }
    return listOf<PageRow>(
        PageRow.Slot {
            ListRow(
                "Follow system",
                subtitle = "A dark theme while the phone is dark, a light one while it is light",
                onClick = { Themes.followSystem = !Themes.followSystem },
                trailing = { AccentSwitch(checked = Themes.followSystem, onCheckedChange = { Themes.followSystem = it }) },
                modifier = Modifier.testTag("follow-system"),
            )
        },
    ) + pickers.map { (slot, icon) ->
        val title = Route.ThemePicker(slot).title
        PageRow.Nav(title, Themes.nameOf(slot), icon, active = true) { it.open(Route.ThemePicker(slot)) }
    }
}

/** Generated from the pages and the sample screens, so it lists exactly what is not real yet. */
private fun previewFeatures(): List<PageSection> = listOf(
    PageSection(
        null,
        listOf(
            PageRow.Paragraph(
                "Screens with a small grey dot next to their title show sample data. Entries marked \"$NOT_ACTIVE\" " +
                    "have no effect yet; \"$PARTLY_ACTIVE\" pages mix both.",
            ),
        ),
    ),
    PageSection(
        "Screens with sample data",
        listOf(
            PageRow.Nav("Chief", active = true) { it.open(Route.Chief) },
            PageRow.Nav("Code panel", active = true) { it.open(Route.Code()) },
            PageRow.Nav("Web preview", active = true) { it.open(Route.Browser("vite")) },
            PageRow.Nav("Chat View for other agents", "Codex, OpenCode", active = true) { it.open(Route.Chat(Features.agents.agents.first().id)) },
            PageRow.Nav("Usage, cost and servers", active = true) { it.openSheet(Sheet.Usage) },
            PageRow.Nav("Web servers", active = true) { it.openSheet(Sheet.WebServers) },
            PageRow.Nav("Devices", active = true) { it.openSheet(Sheet.Devices) },
            PageRow.Nav("Terminal history", active = true) { it.openSheet(Sheet.History) },
        ),
    ),
    PageSection(
        "Not active yet elsewhere",
        listOf(
            PageRow.Info("Read aloud", NOT_ACTIVE),
            PageRow.Info("Chat View attachments", NOT_ACTIVE),
            PageRow.Info("Agent menu: mute, Chief, rename, new pane, hand off, move, close", NOT_ACTIVE),
            PageRow.Info("Workspace menus: new agent, new tab, rename, close, Git", NOT_ACTIVE),
            PageRow.Info("Host: test connection, routes, agents, options, doctor", NOT_ACTIVE),
            PageRow.Info("Home: keep screen on, sessions as list, combine sessions", NOT_ACTIVE),
        ),
    ),
    PageSection(
        "Settings pages",
        Page.entries.filter { it != Page.PREVIEW_FEATURES && it.status != Status.REAL }.map { page ->
            val title = if (page.name.startsWith("HOST_")) "Host › ${page.title}" else page.title
            PageRow.Nav(title, if (page.status == Status.PARTLY) PARTLY_ACTIVE else NOT_ACTIVE, active = true) { it.open(Route.SettingsPage(page)) }
        },
    ),
)
