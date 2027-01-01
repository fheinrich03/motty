package dev.motty.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.lerp

/*
 * Parts of the code panel, the usage sheet, Chat View and the in-app browser: the panel scaffold
 * with its floating tab pill, diff colours, change badges and progress bars.
 */

/** Colours of diffs and change counts. */
object CodeColors {
    val added: Color get() = MottyColors.ok
    val removed: Color get() = MottyColors.destructive

    /** Behind added and removed lines. */
    val addedLine: Color get() = MottyColors.background.mix(added, LINE_TINT)
    val removedLine: Color get() = MottyColors.background.mix(removed, LINE_TINT)

    /** The thin bar left of added and removed lines. */
    val addedGutter: Color get() = added
    val removedGutter: Color get() = removed

    /** Lines of syntax-free code. */
    val code: Color get() = MottyColors.text
    val lineNumber: Color get() = MottyColors.textTertiary

    private const val LINE_TINT = 0.16f

    private fun Color.mix(other: Color, amount: Float) = lerp(this, other, amount)
}

/** Series colours for stacked bars and legends. */
object ChartColors {
    val series = listOf(Color(0xFFE5B567), Color(0xFF7DA2F0), Color(0xFF3CCB8A), Color(0xFFEF7DA8))

    /** The empty part of a bar. */
    val track: Color get() = MottyColors.high
}

/** A light sample web page, as the in-app browser shows it. */
object SamplePageColors {
    val paper = Color(0xFFF7F7F9)
    val card = Color(0xFFFFFFFF)
    val ink = Color(0xFF1B1B1F)
    val button = Color(0xFF4F5BD5)
    val onButton = Color(0xFFFFFFFF)
}

/**
 * A full-screen panel laid out like a sheet over the terminal: grab handle, a header with an icon
 * and bold title (Back when [onBack] is set), an optional [subtitle] row, the content, and
 * [bottom] floating over the content at the bottom (the tab pill).
 */
@Composable
fun PanelScaffold(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onBack: (() -> Unit)? = null,
    preview: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    subtitle: (@Composable () -> Unit)? = null,
    bottom: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier.fillMaxSize().background(MottyColors.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            GrabHandle(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 4.dp))
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    HeaderIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                } else {
                    Spacer(Modifier.width(12.dp))
                }
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = MottyColors.text, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    title,
                    color = MottyColors.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (preview) PreviewMarker(Modifier.padding(start = 8.dp))
                Spacer(Modifier.weight(1f))
                actions()
            }
            if (subtitle != null) {
                Box(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 8.dp)) { subtitle() }
            }
            Column(Modifier.weight(1f).fillMaxWidth(), content = content)
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp), content = bottom)
    }
}

/** Icon-only tabs on a floating dark pill; the selected tab sits on a lighter pill. */
@Composable
fun FloatingTabPill(options: List<Segment>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(MottyShapes.pill).background(MottyColors.raised).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            val isSelected = index == selected
            Box(
                Modifier
                    .clip(MottyShapes.pill)
                    .background(if (isSelected) MottyColors.high else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(index) }
                    .then(if (option.tag != null) Modifier.testTag(option.tag) else Modifier)
                    .size(width = 76.dp, height = 46.dp),
                contentAlignment = Alignment.Center,
            ) {
                val icon = option.icon
                if (icon != null) {
                    Icon(icon, contentDescription = option.label, tint = if (isSelected) MottyColors.text else MottyColors.textSecondary, modifier = Modifier.size(24.dp))
                } else {
                    Text(option.label, color = if (isSelected) MottyColors.text else MottyColors.textSecondary, fontSize = 15.sp)
                }
            }
        }
    }
}

/** The one-letter kind of a changed file (M, A, D, U) on a small green square. */
@Composable
fun ChangeBadge(letter: String, modifier: Modifier = Modifier) {
    Box(
        modifier.size(28.dp).clip(MottyShapes.small).background(MottyColors.accentContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, color = MottyColors.accent, fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** Added and removed line counts: green `+n`, red `-n`; a zero count is left out. */
@Composable
fun DiffStat(added: Int, removed: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (added > 0) Text("+$added", color = CodeColors.added, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
        if (added > 0 && removed > 0) Spacer(Modifier.width(6.dp))
        if (removed > 0) Text("-$removed", color = CodeColors.removed, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
    }
}

/** Material's linear progress bar, thin and rounded; [marker] draws a tick where the pace should be. */
@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier, color: Color = MottyColors.accent, marker: Float? = null, height: Dp = 6.dp) {
    Box(modifier.fillMaxWidth().height(height)) {
        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxSize(),
            color = color,
            trackColor = ChartColors.track,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        if (marker != null) {
            Row(Modifier.fillMaxSize()) {
                val position = marker.coerceIn(0f, 1f)
                if (position > 0f) Spacer(Modifier.weight(position))
                Box(Modifier.width(2.dp).fillMaxHeight().background(MottyColors.text))
                if (position < 1f) Spacer(Modifier.weight(1f - position))
            }
        }
    }
}

/** Material's circular progress indicator as a ring filled to [fraction], with an optional number in the middle. */
@Composable
fun ProgressRing(fraction: Float, modifier: Modifier = Modifier, size: Dp = 32.dp, color: Color = MottyColors.accent, label: String? = null) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier.size(size),
            color = color,
            strokeWidth = 3.dp,
            trackColor = ChartColors.track,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
        if (label != null) Text(label, color = MottyColors.text, fontSize = 11.sp)
    }
}

/** Material's card as a rounded dark block with padding, for free content (charts, stats, messages). */
@Composable
fun ContentCard(modifier: Modifier = Modifier, color: Color = MottyColors.card, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = MottyShapes.card,
        colors = CardDefaults.cardColors(containerColor = color, contentColor = MottyColors.text),
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/** A bold white section title with a grey count, as in the code panel ("Unstaged 3"). */
@Composable
fun PanelSection(text: String, modifier: Modifier = Modifier, count: Int? = null) {
    Row(modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = MottyColors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (count != null) Text(count.toString(), color = MottyColors.textSecondary, fontSize = 15.sp)
    }
}

/** Material's checkbox in the accent colour, e.g. "Viewed" on a diff. */
@Composable
fun AccentCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = CheckboxDefaults.colors(
            checkedColor = MottyColors.accent,
            uncheckedColor = MottyColors.textSecondary,
            checkmarkColor = MottyColors.onAccent,
        ),
    )
}

/** Material's icon toggle button: grey when off, green when on, e.g. line wrap. */
@Composable
fun ToggleIconButton(icon: ImageVector, contentDescription: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    IconToggleButton(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier) {
        Icon(icon, contentDescription = contentDescription, tint = if (checked) MottyColors.accent else MottyColors.textSecondary)
    }
}

/** Material's surface as a floating dark pill holding controls, e.g. the browser's address bar. */
@Composable
fun FloatingBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        shape = MottyShapes.pill,
        color = MottyColors.raised,
        contentColor = MottyColors.text,
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** Material's surface as a rounded dark block for free content: tool calls, plans, asks, the composer. */
@Composable
fun BlockSurface(modifier: Modifier = Modifier, color: Color = MottyColors.card, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = modifier.fillMaxWidth(), shape = MottyShapes.card, color = color, contentColor = MottyColors.text) {
        Column(content = content)
    }
}

/** Material's surface as a small dark pill that wraps its content, e.g. the Chief's counters. */
@Composable
fun PillSurface(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Surface(modifier = modifier, shape = MottyShapes.pill, color = MottyColors.raised, contentColor = MottyColors.text) {
        Row(verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** Material's button as a compact green pill that only takes the room of its label, e.g. "Approve" in a bar. */
@Composable
fun CompactButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        shape = MottyShapes.pill,
        colors = ButtonDefaults.buttonColors(containerColor = MottyColors.accent, contentColor = MottyColors.onAccent),
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}
