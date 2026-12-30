package dev.motty.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One option of a [SegmentPill]: a label, an icon, or both, and an optional test tag. */
data class Segment(val label: String, val icon: ImageVector? = null, val tag: String? = null)

/**
 * A rounded track with options side by side; the selected one sits on a lighter pill. Used instead
 * of tabs and Material's segmented buttons. Icon-only options show the label as content description.
 */
@Composable
fun SegmentPill(
    options: List<Segment>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    container: Color = MottyColors.card,
    active: Color = MottyColors.high,
) {
    Row(
        modifier.clip(MottyShapes.pill).background(container).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            val isSelected = index == selected
            val color = if (isSelected) MottyColors.text else MottyColors.textSecondary
            Box(
                Modifier
                    .clip(MottyShapes.pill)
                    .background(if (isSelected) active else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(index) }
                    .then(if (option.tag != null) Modifier.testTag(option.tag) else Modifier)
                    .heightIn(min = 36.dp)
                    .padding(horizontal = if (option.icon != null) 12.dp else 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (option.icon != null) {
                    Icon(option.icon, contentDescription = option.label, tint = color, modifier = Modifier.size(24.dp))
                } else {
                    Text(
                        option.label,
                        color = color,
                        fontSize = 15.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** A rounded filter chip: white with black text when selected, dark grey otherwise. */
@Composable
fun PillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = MottyColors.textSecondary,
    outlined: Boolean = false,
) {
    Row(
        modifier
            .clip(MottyShapes.pill)
            .background(if (selected && !outlined) Color.White else if (selected) MottyColors.accentContainer else MottyColors.card)
            .then(if (outlined && selected) Modifier.border(1.dp, MottyColors.accent, MottyShapes.pill) else Modifier)
            .clickable(onClick = onClick)
            .height(40.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
        Text(
            text,
            color = when {
                selected && outlined -> MottyColors.accent
                selected -> Color.Black
                else -> MottyColors.text
            },
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** A round icon button on a dark circle, e.g. Search and Filter beside the host chips. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = MottyColors.card,
    tint: Color = MottyColors.text,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(container)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** A bare icon button for page headers: no circle, just the line icon. */
@Composable
fun HeaderIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = MottyColors.text) {
    Box(
        modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(26.dp))
    }
}

/** The big round green button in the bottom-right corner. */
@Composable
fun AccentFab(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(68.dp)
            .shadow(12.dp, CircleShape, ambientColor = MottyColors.accent, spotColor = MottyColors.accent)
            .clip(CircleShape)
            .background(MottyColors.accent)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = MottyColors.onAccent, modifier = Modifier.size(30.dp))
    }
}

/** The main action of a form or sheet: a full-width green pill. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(MottyShapes.pill)
            .background(if (enabled) MottyColors.accent else MottyColors.high)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) MottyColors.onAccent else MottyColors.textTertiary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

/** A secondary action: a dark pill with green (or [contentColor]) text. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, contentColor: Color = MottyColors.accent) {
    Box(
        modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(MottyShapes.pill)
            .background(MottyColors.high)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = contentColor, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

/** A destructive action at the end of a page: red text on a dark red pill. */
@Composable
fun DestructiveButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(54.dp)
            .clip(MottyShapes.pill)
            .background(MottyColors.destructiveContainer)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = MottyColors.destructive, fontSize = 17.sp)
    }
}

/** A small green text action, e.g. "Test all" beside a section label. */
@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = MottyColors.accent) {
    Text(
        text,
        color = color,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier.clip(MottyShapes.small).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

/**
 * A filled, borderless text field with an optional label above it, as in motty's forms and search
 * bars. [leading] is an icon inside the field on the left.
 */
@Composable
fun FilledField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    mono: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    leading: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    container: Color = MottyColors.card,
    shape: androidx.compose.ui.graphics.Shape = MottyShapes.card,
) {
    val textStyle = (if (mono) MottyType.meta.copy(fontSize = 16.sp) else MottyType.rowTitle).copy(color = MottyColors.text)
    Column(modifier) {
        if (label != null) {
            Text(label, style = MottyType.rowTitle, color = MottyColors.text, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = minLines,
            textStyle = textStyle,
            cursorBrush = SolidColor(MottyColors.accent),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(container)
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                ) {
                    if (leading != null) {
                        Icon(leading, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(placeholder, style = textStyle.copy(color = MottyColors.textTertiary), maxLines = if (singleLine) 1 else Int.MAX_VALUE)
                        }
                        inner()
                    }
                    if (trailing != null) {
                        Spacer(Modifier.width(8.dp))
                        trailing()
                    }
                }
            },
        )
    }
}

/** A round letter mark for an agent kind or a host, used instead of vendor logos. */
@Composable
fun LetterMark(letters: String, color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Box(
        modifier.size(size).clip(MottyShapes.small).background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letters,
            color = color,
            fontWeight = FontWeight.Bold,
            fontFamily = MottyType.mono,
            fontSize = if (size >= 32.dp) 13.sp else 9.sp,
            maxLines = 1,
        )
    }
}
