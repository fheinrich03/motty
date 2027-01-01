package dev.motty.ui

import android.content.ClipboardManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.motty.data.AppSettings
import dev.motty.input.InputSettingsStore
import dev.motty.input.VolumeKeys
import dev.motty.terminal.TerminalKey
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.render.TerminalSurfaceView
import dev.motty.ui.design.Keycap
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.RoundIconButton
import dev.motty.ui.design.TerminalSheetTop
import dev.motty.ui.design.Text
import dev.motty.ui.design.TransportPill
import dev.motty.ui.design.toast
import dev.motty.ui.voice.DictationBar
import dev.motty.ui.voice.DictationPrompts
import dev.motty.ui.voice.rememberDictation

/**
 * The terminal, laid out like a sheet over Home: a grab handle and one-line header (minimize,
 * sidebar, `host: session`, transport, code panel, preview), the terminal, and the floating key
 * bar. Back or a drag down on the header minimizes, so the session waits on Home.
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
) {
    val context = LocalContext.current
    val store = InputSettingsStore.get(context)
    val settings = store.settings
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var sidebarOpen by rememberSaveable { mutableStateOf(false) }
    // What the screen shows, not a remembered guess: Chat View, the sidebar or the system may have closed it.
    val keyboardShown = WindowInsets.isImeVisible
    // The toolbar leaves the screen while dictation runs; its scroll position must outlive that.
    val toolbarScroll = rememberScrollState()
    var dragged by remember { mutableFloatStateOf(0f) }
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
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(top = 6.dp)) {
            TerminalSheetTop(
                Modifier.draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta -> dragged += delta },
                    onDragStarted = { dragged = 0f },
                    onDragStopped = { if (dragged > MINIMIZE_DRAG_PX) onMinimize() },
                ),
            ) {
                HeaderCircle(Icons.Outlined.Remove, "Minimize", MottyColors.minimize, onMinimize)
                Spacer(Modifier.width(8.dp))
                HeaderCircle(Icons.AutoMirrored.Outlined.ViewSidebar, "Sidebar", MottyColors.sidebar) { sidebarOpen = true }
                Text(
                    listOfNotNull(title, subtitle?.substringAfter(" · ")).joinToString(": "),
                    color = if (connected) MottyColors.text else MottyColors.textSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp).testTag("terminal-title"),
                )
                TransportPill(if (connected) transport else "offline", Modifier.testTag("terminal-transport"))
                Spacer(Modifier.width(8.dp))
                HeaderCircle(Icons.Outlined.AccountTree, "Diff", MottyColors.diff, onOpenCode)
                Spacer(Modifier.width(8.dp))
                HeaderCircle(Icons.Outlined.Explore, "Web preview", MottyColors.compass, onOpenPreview)
            }
            // A new text size needs a new view; the session stays attached to the old one until then.
            val textSize = AppSettings.terminalTextSize.label.toFloat()
            key(textSize) {
            AndroidView(
                factory = { context ->
                    TerminalSurfaceView(context, textSize).apply {
                        attach(session)
                        keyInterceptor = { event -> VolumeKeys.handle(event, store.settings, session) }
                        post { showKeyboard() }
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
                        ToolbarIcon(Icons.AutoMirrored.Outlined.FormatListBulleted, "Sessions") { sidebarOpen = true }
                        ToolbarIcon(Icons.Outlined.ContentPaste, "Paste") {
                            val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (text.isNullOrEmpty()) {
                                toast(context, "Clipboard is empty")
                            } else if (!session.paste(text)) {
                                toast(context, "Not pasted: the text has control characters")
                            }
                        }
                        ToolbarIcon(Icons.Outlined.History, "History", onClick = onOpenHistory)
                        ToolbarIcon(Icons.Outlined.Mic, "Dictate", modifier = Modifier.testTag("toolbar-dictate")) { dictation.start() }
                    },
                ) {
                    if (onOpenChat != null) {
                        ToolbarIcon(Icons.AutoMirrored.Outlined.Chat, "Chat View", plain = true, modifier = Modifier.testTag("toolbar-chat-view"), onClick = onOpenChat)
                    }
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
private fun HeaderCircle(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    RoundIconButton(
        icon,
        label,
        onClick,
        modifier = Modifier.testTag("terminal-$label"),
        container = color,
        tint = Color.Black,
        size = 28.dp,
        iconSize = 17.dp,
    )
}

@Composable
private fun ToolbarIcon(icon: ImageVector, label: String, plain: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Keycap(modifier.clip(CircleShape).clickable(onClick = onClick), icon = icon, contentDescription = label, plain = plain)
}

/** How far the header must be dragged down to minimize. */
private const val MINIMIZE_DRAG_PX = 120f
