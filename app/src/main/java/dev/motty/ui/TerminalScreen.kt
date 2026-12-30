package dev.motty.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.motty.input.InputSettingsStore
import dev.motty.input.VolumeKeys
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.render.TerminalSurfaceView

@Composable
fun TerminalScreen(
    session: TerminalSession,
    title: String,
    connected: Boolean,
    onDisconnect: () -> Unit,
    onMinimize: () -> Unit = onDisconnect,
) {
    val store = InputSettingsStore.get(LocalContext.current)
    val settings = store.settings
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var terminalView by remember { mutableStateOf<TerminalSurfaceView?>(null) }
    // Back minimizes: the session stays open and waits on Home.
    BackHandler(onBack = onMinimize)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (connected) "connected" else "offline",
                    color = if (connected) Color(0xFF7FE0B4) else Color(0xFFB0B0B0),
                    style = MaterialTheme.typography.labelSmall,
                )
                TextButton(onClick = onMinimize) { Text("Minimize") }
                TextButton(onClick = onDisconnect) { Text("Close") }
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
            TerminalToolbar(
                session = session,
                settings = settings,
                panelOpen = panelOpen,
                onTogglePanel = { panelOpen = !panelOpen },
                onSelectGroup = { group -> store.update { it.copy(panelGroup = group) } },
                onOpenSettings = { settingsOpen = true },
            )
        }
        if (settingsOpen) {
            InputSettingsScreen(
                settings = settings,
                onChange = store::update,
                onClose = {
                    settingsOpen = false
                    // A text field in the settings took focus; the volume keys need it back on the terminal.
                    terminalView?.requestFocus()
                },
            )
        }
    }
}
