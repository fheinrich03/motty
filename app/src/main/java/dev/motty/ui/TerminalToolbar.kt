package dev.motty.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import dev.motty.input.DpadSide
import dev.motty.input.InputSettings
import dev.motty.input.KeyNotation
import dev.motty.input.Shortcut
import dev.motty.input.Shortcuts
import dev.motty.input.sendSteps
import dev.motty.terminal.TerminalKey
import dev.motty.terminal.TerminalSession
import dev.motty.ui.design.FloatingKeyBar
import dev.motty.ui.design.Keycap
import dev.motty.ui.design.KeycapBox
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PillChip
import dev.motty.ui.design.Text
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The floating key bar under the terminal: the keys a phone keyboard lacks, an optional D-pad
 * and [extras] scroll; [trailing] and the shortcut-panel key (✳) stay put on the right. The panel
 * opens above the keys inside the bar. The caller owns [scrollState] so the position survives the
 * bar leaving the screen, e.g. while dictation replaces it.
 */
@Composable
fun TerminalToolbar(
    session: TerminalSession,
    settings: InputSettings,
    panelOpen: Boolean,
    onTogglePanel: () -> Unit,
    onSelectGroup: (String) -> Unit,
    onOpenSettings: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    extras: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    FloatingKeyBar(
        Modifier.testTag("terminal-toolbar"),
        panel = if (panelOpen) ({ ShortcutPanel(session, settings, onSelectGroup, onOpenSettings) }) else null,
    ) {
        Row(
            Modifier.weight(1f).testTag("toolbar-scroll").horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (settings.dpad == DpadSide.LEFT) Dpad(session)
            for (key in settings.visibleKeys) {
                ToolbarKey(key.label, active = key.isLatched(session), repeats = key.repeats) {
                    key.press(session, settings.prefixSteps)
                }
            }
            if (settings.dpad == DpadSide.RIGHT) Dpad(session)
            extras()
        }
        ToolbarKey("✳", active = panelOpen, plain = true, onPress = onTogglePanel)
        trailing()
    }
}

/** A key that fires on release, or while held when it [repeats]; a scroll of the row cancels it. */
@Composable
private fun ToolbarKey(label: String, active: Boolean = false, repeats: Boolean = false, plain: Boolean = false, onPress: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val currentOnPress by rememberUpdatedState(onPress)
    Keycap(
        label = label,
        active = active,
        pressed = pressed,
        plain = plain,
        modifier = Modifier.pointerInput(repeats) {
            awaitEachGesture {
                awaitFirstDown()
                pressed = true
                try {
                    if (!repeats) {
                        if (waitForUpOrCancellation() != null) currentOnPress()
                        return@awaitEachGesture
                    }
                    // A quick tap sends once; holding past the delay sends and then repeats.
                    val released = withTimeoutOrNull(REPEAT_DELAY_MS) { waitForUpOrCancellation() != null }
                    if (released != null) {
                        if (released) currentOnPress()
                        return@awaitEachGesture
                    }
                    currentOnPress()
                    while (withTimeoutOrNull(REPEAT_INTERVAL_MS) { waitForUpOrCancellation() ?: Unit } == null) {
                        currentOnPress()
                    }
                } finally {
                    pressed = false
                }
            }
        },
    )
}

/**
 * Arrow keys for one thumb. Slide from the touch point to send an arrow, and hold off-centre to
 * repeat it, faster the further out; a plain tap sends the arrow on the tapped side.
 */
@Composable
private fun Dpad(session: TerminalSession, modifier: Modifier = Modifier) {
    var direction by remember { mutableStateOf<Int?>(null) }
    val currentSession by rememberUpdatedState(session)
    KeycapBox(
        modifier
            .size(width = 72.dp, height = 44.dp)
            .pointerInput(Unit) {
                val threshold = 12.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var position = down.position
                    var current: Int? = null
                    var sentAny = false
                    var nextRepeat = 0L
                    while (true) {
                        val event = withTimeoutOrNull(DPAD_TICK_MS) { awaitPointerEvent() }
                        if (event != null) {
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                            position = change.position
                        }
                        val drag = position - down.position
                        val distance = hypot(drag.x, drag.y)
                        val next = if (distance >= threshold) arrowFor(drag) else null
                        val now = SystemClock.uptimeMillis()
                        if (next != null && (next != current || now >= nextRepeat)) {
                            val interval = if (distance >= threshold * FAST_DISTANCE) DPAD_FAST_MS else DPAD_REPEAT_MS
                            nextRepeat = now + if (next != current) REPEAT_DELAY_MS else interval
                            currentSession.sendKey(next)
                            sentAny = true
                        }
                        current = next
                        direction = next
                    }
                    if (!sentAny) {
                        val centre = Offset(size.width / 2f, size.height / 2f)
                        val offset = position - centre
                        val normalized = Offset(offset.x / centre.x, offset.y / centre.y)
                        if (hypot(normalized.x, normalized.y) > DEAD_ZONE) currentSession.sendKey(arrowFor(normalized))
                    }
                    direction = null
                }
            },
    ) {
        DpadArrow("▲", TerminalKey.UP, direction, Alignment.TopCenter)
        DpadArrow("▼", TerminalKey.DOWN, direction, Alignment.BottomCenter)
        DpadArrow("◀", TerminalKey.LEFT, direction, Alignment.CenterStart)
        DpadArrow("▶", TerminalKey.RIGHT, direction, Alignment.CenterEnd)
    }
}

@Composable
private fun BoxScope.DpadArrow(
    glyph: String,
    key: Int,
    active: Int?,
    alignment: Alignment,
) {
    Text(
        glyph,
        color = if (active == key) MottyColors.accent else MottyColors.textSecondary,
        fontSize = 11.sp,
        modifier = Modifier.align(alignment).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

private fun arrowFor(vector: Offset): Int = if (abs(vector.x) > abs(vector.y)) {
    if (vector.x > 0) TerminalKey.RIGHT else TerminalKey.LEFT
} else {
    if (vector.y > 0) TerminalKey.DOWN else TerminalKey.UP
}

/** Groups of shortcuts (tmux, the agents, the user's own); a tap sends the key sequence. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutPanel(
    session: TerminalSession,
    settings: InputSettings,
    onSelectGroup: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val groups = Shortcuts.groups(settings.shortcuts)
    val group = groups.firstOrNull { it.id == settings.panelGroup } ?: groups.first()
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 4.dp, bottom = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (g in groups) {
                PanelChip(g.title, selected = g.id == group.id) { onSelectGroup(g.id) }
            }
            PanelChip("Settings", selected = false, onClick = onOpenSettings)
        }
        FlowRow(
            Modifier.fillMaxWidth().heightIn(max = 168.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (group.shortcuts.isEmpty()) {
                Text(
                    "No shortcuts of your own yet. Add them in Settings.",
                    color = MottyColors.textSecondary,
                    style = MottyType.rowSubtitle,
                    modifier = Modifier.padding(8.dp),
                )
            }
            for (shortcut in group.shortcuts) {
                ShortcutButton(shortcut) { send(session, shortcut, settings) }
            }
        }
    }
}

private fun send(session: TerminalSession, shortcut: Shortcut, settings: InputSettings) {
    KeyNotation.parse(shortcut.keys, settings.prefixSteps)?.let { session.sendSteps(it) }
}

@Composable
private fun PanelChip(label: String, selected: Boolean, onClick: () -> Unit) {
    PillChip(label, selected = selected, onClick = onClick)
}

@Composable
private fun ShortcutButton(shortcut: Shortcut, onClick: () -> Unit) {
    Column(Modifier.clip(MottyShapes.small).background(MottyColors.card).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(shortcut.label.ifBlank { shortcut.keys }, color = MottyColors.text, style = MottyType.rowSubtitle)
        Text(shortcut.keys, color = MottyColors.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
}

private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_INTERVAL_MS = 50L
private const val DPAD_TICK_MS = 16L
private const val DPAD_REPEAT_MS = 90L
private const val DPAD_FAST_MS = 35L
private const val FAST_DISTANCE = 3f
private const val DEAD_ZONE = 0.25f
