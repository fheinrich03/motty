package dev.motty.ui.design

import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One option of a [SegmentPill]: a label, an icon, or both, an optional test tag, and a [badge] dot for "needs you". */
data class Segment(val label: String, val icon: ImageVector? = null, val tag: String? = null, val badge: Boolean = false)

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
                if (option.badge) {
                    StatusDot(MottyColors.attention, Modifier.align(Alignment.TopEnd).testTag("${option.tag ?: option.label}-badge"))
                }
            }
        }
    }
}

/** Material's filter chip as a rounded pill: white with black text when selected, dark grey otherwise. */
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
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1) },
        modifier = modifier.height(40.dp),
        leadingIcon = if (icon != null) {
            { Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp)) }
        } else {
            null
        },
        shape = MottyShapes.pill,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MottyColors.card,
            labelColor = MottyColors.text,
            selectedContainerColor = if (outlined) MottyColors.accentContainer else MottyColors.text,
            selectedLabelColor = if (outlined) MottyColors.accent else MottyColors.background,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Color.Transparent,
            selectedBorderColor = if (outlined) MottyColors.accent else Color.Transparent,
            selectedBorderWidth = 1.dp,
        ),
    )
}

/** Material's filled icon button on a dark circle, e.g. Search and Filter beside the host chips. */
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
    // Small header circles keep their size instead of growing to the 48 dp touch target.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        FilledIconButton(
            onClick = onClick,
            modifier = modifier.size(size),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = container, contentColor = tint),
        ) {
            Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
}

/** Material's icon button for page headers: no circle, just the line icon. */
@Composable
fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MottyColors.text,
    size: Dp = 48.dp,
    iconSize: Dp = 26.dp,
) {
    IconButton(onClick = onClick, modifier = modifier.size(size)) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** Material's floating action button as the big round green button in the bottom-right corner. */
@Composable
fun AccentFab(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier.size(60.dp),
        shape = CircleShape,
        containerColor = MottyColors.accent,
        contentColor = MottyColors.onAccent,
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(28.dp))
    }
}

/** The main action of a form or sheet: Material's button as a full-width green pill. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(48.dp),
        enabled = enabled,
        shape = MottyShapes.pill,
        colors = ButtonDefaults.buttonColors(
            containerColor = MottyColors.accent,
            contentColor = MottyColors.onAccent,
            disabledContainerColor = MottyColors.high,
            disabledContentColor = MottyColors.textTertiary,
        ),
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** A secondary action: a dark pill with green (or [contentColor]) text. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, contentColor: Color = MottyColors.accent) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(48.dp),
        shape = MottyShapes.pill,
        colors = ButtonDefaults.buttonColors(containerColor = MottyColors.high, contentColor = contentColor),
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** A destructive action at the end of a page: red text on a dark red pill. */
@Composable
fun DestructiveButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).height(48.dp),
        shape = MottyShapes.pill,
        colors = ButtonDefaults.buttonColors(containerColor = MottyColors.destructiveContainer, contentColor = MottyColors.destructive),
    ) {
        Text(text, fontSize = 16.sp)
    }
}

/** Material's text button as a small green action, e.g. "Test all" beside a section label. */
@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = MottyColors.accent) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = color),
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * Material's filled text field without the underline, with an optional label above it, as in
 * motty's forms and search bars. [leading] is an icon inside the field on the left.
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
    /** A multi-line field grows to this many lines, then scrolls inside itself. */
    maxLines: Int = Int.MAX_VALUE,
    leading: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    container: Color = MottyColors.card,
    shape: androidx.compose.ui.graphics.Shape = MottyShapes.card,
) {
    val textStyle = if (mono) MottyType.meta.copy(fontSize = 15.sp) else MottyType.rowTitle
    Column(modifier) {
        if (label != null) {
            Text(label, style = MottyType.rowTitle, color = MottyColors.text, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
        }
        TextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = textStyle,
            placeholder = if (placeholder != null) {
                { Text(placeholder, style = textStyle, maxLines = if (singleLine) 1 else Int.MAX_VALUE) }
            } else {
                null
            },
            leadingIcon = if (leading != null) {
                { Icon(leading, contentDescription = null, modifier = Modifier.size(20.dp)) }
            } else {
                null
            },
            trailingIcon = trailing,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else maxLines,
            minLines = minLines,
            shape = shape,
            colors = TextFieldDefaults.colors(
                focusedTextColor = MottyColors.text,
                unfocusedTextColor = MottyColors.text,
                focusedContainerColor = container,
                unfocusedContainerColor = container,
                disabledContainerColor = container,
                cursorColor = MottyColors.accent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                focusedLeadingIconColor = MottyColors.textSecondary,
                unfocusedLeadingIconColor = MottyColors.textSecondary,
                focusedTrailingIconColor = MottyColors.text,
                unfocusedTrailingIconColor = MottyColors.text,
                focusedPlaceholderColor = MottyColors.textTertiary,
                unfocusedPlaceholderColor = MottyColors.textTertiary,
            ),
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
