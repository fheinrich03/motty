package dev.motty.ui

import android.content.ClipboardManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import dev.motty.data.AppSettings
import dev.motty.input.InputSettingsStore
import dev.motty.input.VolumeKeys
import dev.motty.terminal.TerminalKey
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.render.TerminalSurfaceView
import dev.motty.ui.design.Keycap
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.toast
import dev.motty.ui.voice.DictationBar
import dev.motty.ui.voice.DictationPrompts
import dev.motty.ui.voice.rememberDictation

/**
 * Terminal View: the shared [SessionTopBar] (back, title, Chat/Terminal toggle, Diff, Web preview,
 * overflow), the terminal, and the floating key bar with input helpers only. Back or a drag down on
 * the top bar minimizes, so the session waits on Home.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TerminalScreen(
    session: TerminalSession,
    title: String,
    connected: Boolean,
    onDisconnect: () -> Unit,
    onMinimize: () -> Unit = onDisconnect,
    subtitle: String? = null,
    transport: String = "SSH",
    onOpenCode: () -> Unit = {},
    onOpenPreview: () -> Unit = {},
    /** Switches this session to Chat View; null hides the key (no tmux session or no Claude Code in it). */
    onOpenChat: (() -> Unit)? = null,
    onOpenHistory: () -> Unit = {},
    sidebar: (@Composable (onClose: () -> Unit) -> Unit)? = null,
    /** The caller owns the key bar's scroll position so it survives a round trip through Chat View. */
    toolbarScroll: ScrollState = rememberScrollState(),
    /** False when coming back from Chat View: the keyboard stays as closed as the user left it. */
    showKeyboardOnOpen: Boolean = true,
) {
    val context = LocalContext.current
    val store = InputSettingsStore.get(context)
    val settings = store.settings
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var sidebarOpen by rememberSaveable { mutableStateOf(false) }
    // What the screen shows, not a remembered guess: Chat View, the sidebar or the system may have closed it.
    val keyboardShown = WindowInsets.isImeVisible
    var terminalView by remember { mutableStateOf<TerminalSurfaceView?>(null) }
    fun refocus() {
        terminalView?.requestFocus()
    }
    // The transcript is pasted like text from the clipboard; Auto send presses Enter after it.
    val dictation = rememberDictation("terminal") { text ->
        if (!session.paste(text)) {
            toast(context, "Not inserted: the transcript has control characters")
        } else if (AppSettings.voiceAutoSend.value) {
            session.sendKey(TerminalKey.ENTER, applyLatched = false)
        }
        refocus()
    }
    BackHandler(onBack = onMinimize)
    Box(Modifier.fillMaxSize().background(MottyColors.background)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            SessionTopBar(
                title = subtitle?.substringAfter(" · ")?.takeIf { it.isNotEmpty() } ?: title,
                label = listOfNotNull("Terminal", if (connected) transport else "offline", title.takeIf { subtitle != null }).joinToString(" · "),
                current = SessionView.TERMINAL,
                onBack = onMinimize,
                onSwitchView = onOpenChat,
                onOpenCode = onOpenCode,
                onOpenPreview = onOpenPreview,
                menu = listOfNotNull(
                    if (sidebar != null) BarMenuItem("Sessions", Icons.AutoMirrored.Outlined.FormatListBulleted) { sidebarOpen = true } else null,
                    BarMenuItem("History", Icons.Outlined.History, onOpenHistory),
                ),
                titleTag = "terminal-title",
                dimmed = !connected,
            )
            // A new text size needs a new view; the session stays attached to the old one until then.
            val textSize = AppSettings.terminalTextSize.label.toFloat()
            key(textSize) {
            AndroidView(
                factory = { context ->
                    TerminalSurfaceView(context, textSize).apply {
                        attach(session)
                        keyInterceptor = { event -> VolumeKeys.handle(event, store.settings, session) }
                        post { if (showKeyboardOnOpen) showKeyboard() else requestFocus() }
                    }.also { terminalView = it }
                },
                update = { view ->
                    view.attach(session)
                    view.keyInterceptor = { event -> VolumeKeys.handle(event, store.settings, session) }
                },
                onRelease = { view ->
                    view.detach()
                    terminalView = null
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            }
            DictationPrompts(dictation)
            if (dictation.active) {
                DictationBar(dictation, container = MottyColors.background)
            } else {
                TerminalToolbar(
                    session = session,
                    settings = settings,
                    panelOpen = panelOpen,
                    onTogglePanel = { panelOpen = !panelOpen },
                    onSelectGroup = { group -> store.update { it.copy(panelGroup = group) } },
                    onOpenSettings = { settingsOpen = true },
                    scrollState = toolbarScroll,
                    extras = {
                        ToolbarIcon(Icons.Outlined.ContentPaste, "Paste") {
                            val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (text.isNullOrEmpty()) {
                                toast(context, "Clipboard is empty")
                            } else if (!session.paste(text)) {
                                toast(context, "Not pasted: the text has control characters")
                            }
                        }
                        ToolbarIcon(Icons.Outlined.Mic, "Dictate", modifier = Modifier.testTag("toolbar-dictate")) { dictation.start() }
                    },
                ) {
                    ToolbarIcon(
                        if (keyboardShown) Icons.Outlined.KeyboardHide else Icons.Outlined.Keyboard,
                        if (keyboardShown) "Hide keyboard" else "Show keyboard",
                        plain = true,
                        modifier = Modifier.testTag("toolbar-keyboard"),
                    ) {
                        val view = terminalView ?: return@ToolbarIcon
                        if (keyboardShown) {
                            context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
                        } else {
                            view.showKeyboard()
                        }
                    }
                }
            }
        }
        if (settingsOpen) {
            InputSettingsScreen(
                settings = settings,
                onChange = store::update,
                onClose = {
                    settingsOpen = false
                    // A text field in the settings took focus; the volume keys need it back on the terminal.
                    refocus()
                },
            )
        }
        if (sidebarOpen && sidebar != null) {
            sidebar {
                sidebarOpen = false
                refocus()
            }
        }
    }
}

@Composable
private fun ToolbarIcon(icon: ImageVector, label: String, plain: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Keycap(modifier.clip(CircleShape).clickable(onClick = onClick), icon = icon, contentDescription = label, plain = plain)
}
