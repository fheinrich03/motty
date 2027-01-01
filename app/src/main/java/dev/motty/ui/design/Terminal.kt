package dev.motty.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable

/*
 * Parts of the terminal screen: its rounded sheet-like header, the floating key bar under it,
 * the round keys on that bar and the transport pill.
 */

/** The terminal's top: rounded corners and a grab handle above a one-line header. */
@Composable
fun TerminalSheetTop(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(MottyColors.terminal),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GrabHandle(Modifier.padding(top = 6.dp, bottom = 4.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** "Mosh" or "SSH" in a small coloured pill. */
@Composable
fun TransportPill(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = MottyColors.onTransport,
        fontSize = 12.sp,
        modifier = modifier.clip(MottyShapes.pill).background(MottyColors.transport).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** A floating pill in the background colour holding round keys, with room for a panel above the keys. */
@Composable
fun FloatingKeyBar(modifier: Modifier = Modifier, panel: (@Composable ColumnScope.() -> Unit)? = null, keys: @Composable RowScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(MottyColors.background)
            .padding(6.dp),
    ) {
        panel?.invoke(this)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = keys)
    }
}

/** The look of one round key: a label or an icon on a dark circle, green while latched or active. */
@Composable
fun Keycap(
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: ImageVector? = null,
    contentDescription: String? = label,
    active: Boolean = false,
    pressed: Boolean = false,
    plain: Boolean = false,
) {
    val container = when {
        active -> MottyColors.accent
        pressed -> MottyColors.high
        plain -> Color.Transparent
        else -> MottyColors.card
    }
    val content = if (active) MottyColors.onAccent else MottyColors.text
    Box(
        modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = contentDescription, tint = content, modifier = Modifier.size(22.dp))
        } else if (label != null) {
            Text(label, color = content, fontFamily = FontFamily.Monospace, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 12.dp))
        }
    }
}

/** A box laid out like a [Keycap], for keys with their own drawing such as the D-pad. */
@Composable
fun KeycapBox(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.heightIn(min = 44.dp).clip(MottyShapes.pill).background(MottyColors.card), contentAlignment = Alignment.Center, content = content)
}
