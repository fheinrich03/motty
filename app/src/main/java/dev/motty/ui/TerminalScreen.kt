package dev.motty.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.motty.terminal.TerminalKey
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.render.TerminalSurfaceView

@Composable
fun TerminalScreen(
    session: TerminalSession,
    title: String,
    connected: Boolean,
    onDisconnect: () -> Unit,
) {
    BackHandler(onBack = onDisconnect)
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
            TextButton(onClick = onDisconnect) { Text("Close") }
        }
        AndroidView(
            factory = { context ->
                TerminalSurfaceView(context).apply {
                    attach(session)
                    post { showKeyboard() }
                }
            },
            update = { view -> view.attach(session) },
            onRelease = { view -> view.detach() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        ExtraKeysRow(session)
    }
}

/** Keys a phone keyboard lacks. Ctrl and Alt latch for the next key, typed or tapped. */
@Composable
private fun ExtraKeysRow(session: TerminalSession) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF1C1F24)).horizontalScroll(rememberScrollState()).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ExtraKey("Esc") { session.sendKey(TerminalKey.ESCAPE) }
        ExtraKey("Ctrl", latched = session.ctrlLatched) { session.ctrlLatched = !session.ctrlLatched }
        ExtraKey("Alt", latched = session.altLatched) { session.altLatched = !session.altLatched }
        ExtraKey("Tab") { session.sendKey(TerminalKey.TAB) }
        ExtraKey("←") { session.sendKey(TerminalKey.LEFT) }
        ExtraKey("↓") { session.sendKey(TerminalKey.DOWN) }
        ExtraKey("↑") { session.sendKey(TerminalKey.UP) }
        ExtraKey("→") { session.sendKey(TerminalKey.RIGHT) }
        ExtraKey("Home") { session.sendKey(TerminalKey.HOME) }
        ExtraKey("End") { session.sendKey(TerminalKey.END) }
        ExtraKey("PgUp") { session.sendKey(TerminalKey.PAGE_UP) }
        ExtraKey("PgDn") { session.sendKey(TerminalKey.PAGE_DOWN) }
        for (symbol in listOf("|", "~", "/", "-", "_")) {
            ExtraKey(symbol) { session.typeText(symbol) }
        }
    }
}

@Composable
private fun ExtraKey(label: String, latched: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = if (latched) Color(0xFF7FE0B4) else Color(0xFF2C3038),
        contentColor = if (latched) Color.Black else Color.White,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(label, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
    }
}
