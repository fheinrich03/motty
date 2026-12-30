package dev.motty.ui

import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardHide
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.motty.input.InputSettingsStore
import dev.motty.input.VolumeKeys
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.render.TerminalSurfaceView
import dev.motty.ui.common.PreviewTag
import dev.motty.ui.common.previewToast
import dev.motty.ui.theme.StatusColors

private val HeaderColor = Color(0xFF1C1F24)
private val HeaderContent = Color(0xFFE2E6EA)

/**
 * The terminal: header with minimize, sidebar, title, transport and the diff and preview
 * buttons; the terminal itself; the key toolbar with dictation, Chat View and keyboard at its
 * end. Back minimizes, so the session waits on Home.
 */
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
    onOpenChat: () -> Unit = {},
    onOpenToolbarSettings: () -> Unit = {},
    sidebar: (@Composable (onClose: () -> Unit) -> Unit)? = null,
) {
    val context = LocalContext.current
    val store = InputSettingsStore.get(context)
    val settings = store.settings
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var sidebarOpen by rememberSaveable { mutableStateOf(false) }
    var dictating by remember { mutableStateOf(false) }
    var keyboardShown by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    var terminalView by remember { mutableStateOf<TerminalSurfaceView?>(null) }
    fun refocus() {
        terminalView?.requestFocus()
    }
    BackHandler(onBack = onMinimize)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().background(HeaderColor).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderButton(Icons.Filled.Remove, "Minimize", StatusColors.attention, onMinimize)
                HeaderButton(Icons.AutoMirrored.Filled.ViewSidebar, "Sidebar", StatusColors.ok) { sidebarOpen = true }
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(
                        title,
                        color = HeaderContent,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(subtitle, if (connected) "connected" else "offline").joinToString(" · "),
                        color = if (connected) Color(0xFF7FE0B4) else Color(0xFFB0B0B0),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
                Surface(color = Color(0xFF2C3E50), contentColor = Color(0xFF9FD3FF), shape = MaterialTheme.shapes.small) {
                    Text(transport, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
                HeaderButton(Icons.Filled.AccountTree, "Diff", Color(0xFFF08A4B), onOpenCode)
                HeaderButton(Icons.Filled.Language, "Web preview", Color(0xFF8C8CF0), onOpenPreview)
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = HeaderContent) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Toolbar & shortcuts") }, onClick = {
                            menu = false
                            onOpenToolbarSettings()
                        })
                        DropdownMenuItem(text = { Text("Close session") }, onClick = {
                            menu = false
                            onDisconnect()
                        })
                    }
                }
            }
            AndroidView(
                factory = { context ->
                    TerminalSurfaceView(context).apply {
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
            if (dictating) {
                DictationBar(onStop = {
                    dictating = false
                    refocus()
                })
            } else {
                TerminalToolbar(
                    session = session,
                    settings = settings,
                    panelOpen = panelOpen,
                    onTogglePanel = { panelOpen = !panelOpen },
                    onSelectGroup = { group -> store.update { it.copy(panelGroup = group) } },
                    onOpenSettings = { settingsOpen = true },
                ) {
                    ToolbarIcon(Icons.Filled.Mic, "Dictate") { dictating = true }
                    ToolbarIcon(Icons.AutoMirrored.Filled.Chat, "Chat View", onOpenChat)
                    ToolbarIcon(if (keyboardShown) Icons.Filled.KeyboardHide else Icons.Filled.Keyboard, "Keyboard") {
                        val view = terminalView ?: return@ToolbarIcon
                        if (keyboardShown) {
                            context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(view.windowToken, 0)
                        } else {
                            view.showKeyboard()
                        }
                        keyboardShown = !keyboardShown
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
private fun HeaderButton(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = color, contentColor = Color.Black),
        modifier = Modifier.padding(horizontal = 2.dp).size(32.dp).testTag("terminal-$label"),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ToolbarIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(icon, contentDescription = label, tint = Color.White)
    }
}

/** Shown instead of the toolbar while dictating. */
@Composable
private fun DictationBar(onStop: () -> Unit) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().background(HeaderColor).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Mic, contentDescription = null, tint = Color(0xFFFF6B6B))
        Spacer(Modifier.width(12.dp))
        Text("Dictating…", color = Color.White, modifier = Modifier.weight(1f))
        PreviewTag()
        Spacer(Modifier.width(12.dp))
        FilledIconButton(
            onClick = {
                previewToast(context, "the transcript would be typed into the terminal")
                onStop()
            },
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFFF6B6B), contentColor = Color.White),
        ) { Icon(Icons.Filled.Pause, contentDescription = "Stop dictation") }
    }
}
