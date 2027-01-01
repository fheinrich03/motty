package dev.motty.ui.design

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Grey all-caps label above a group, with optional content on the right (a count, a text action). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text.uppercase(), style = MottyType.sectionLabel, color = MottyColors.textSecondary, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** Material's card as the rounded dark group holding rows, with an optional grey footnote under it. */
@Composable
fun CardGroup(modifier: Modifier = Modifier, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.padding(horizontal = 16.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MottyShapes.card,
            colors = CardDefaults.cardColors(containerColor = MottyColors.card, contentColor = MottyColors.text),
            content = content,
        )
        if (footer != null) Footnote(footer, Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
    }
}

/** Grey explanatory text under a group or on an empty page. */
@Composable
fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MottyType.rowSubtitle, color = MottyColors.textSecondary, modifier = modifier)
}

/** The hairline between two rows of a [CardGroup]. */
@Composable
fun RowDivider(modifier: Modifier = Modifier, inset: Dp = 16.dp) =
    HorizontalDivider(modifier.padding(start = inset), thickness = 1.dp, color = MottyColors.separator)

/**
 * Material's list item as one row of a group: line icon, title, optional subtitle, a grey value on the right and a chevron
 * when it opens something. [trailing] replaces the chevron, e.g. with a switch. [preview] adds the
 * grey dot that marks sample content; [inactive] the "Not active yet" label of an entry without
 * effect, [partlyActive] the "Partly active" one of a page where only some entries work.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = MottyColors.textSecondary,
    subtitle: String? = null,
    subtitleMono: Boolean = false,
    value: String? = null,
    valueColor: Color = MottyColors.textSecondary,
    titleColor: Color = MottyColors.text,
    badge: String? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    preview: Boolean = false,
    inactive: Boolean = false,
    partlyActive: Boolean = false,
) {
    val clickable = onClick != null || onLongClick != null
    // ListItem measures the trailing side first; unbounded, a long value squeezed the title to one
    // letter per line. The value is capped and the label pill wraps below the title.
    ListItem(
        headlineContent = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MottyType.rowTitle, color = titleColor, modifier = Modifier.testTag(ROW_TITLE_TAG))
                if (preview) PreviewMarker()
                if (inactive || partlyActive) NotActiveLabel(partly = !inactive)
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .then(if (clickable) Modifier.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick) else Modifier),
        supportingContent = if (subtitle != null) {
            {
                Text(
                    subtitle,
                    style = if (subtitleMono) MottyType.meta else MottyType.rowSubtitle,
                    color = MottyColors.textSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            null
        },
        leadingContent = if (icon != null) {
            { Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp)) }
        } else {
            null
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value != null) {
                    Text(
                        value,
                        style = MottyType.rowTitle.copy(textAlign = TextAlign.End),
                        color = valueColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = MAX_VALUE_WIDTH),
                    )
                }
                if (badge != null) Badge(badge, Modifier.padding(start = 8.dp))
                when {
                    trailing != null -> Box(Modifier.padding(start = 12.dp)) { trailing() }
                    onClick != null -> Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MottyColors.textSecondary,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** Widest a [ListRow]'s value may get, so the title keeps room on a narrow phone. */
private val MAX_VALUE_WIDTH = 96.dp

/** Test tag of a [ListRow]'s title, for the narrow-width checks. */
const val ROW_TITLE_TAG = "row-title"

/** A row whose only control is a switch; tapping the row toggles it too. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
) {
    ListRow(
        title,
        modifier = modifier,
        icon = icon,
        subtitle = subtitle,
        onClick = { onCheckedChange(!checked) },
        trailing = { AccentSwitch(checked, onCheckedChange) },
    )
}

/** Material's switch in motty's colours: black thumb on green when on, white on grey when off. */
@Composable
fun AccentSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = MottyColors.onAccent,
            checkedTrackColor = MottyColors.accent,
            checkedBorderColor = MottyColors.accent,
            uncheckedThumbColor = MottyColors.textSecondary,
            uncheckedTrackColor = MottyColors.high,
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

/** A tiny green label, e.g. "In use". */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, color: Color = MottyColors.accent, container: Color = MottyColors.accentContainer) {
    Text(
        text,
        style = MottyType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
        color = color,
        modifier = modifier.clip(MottyShapes.small).background(container).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).background(color, CircleShape))
}

/** Grey monospace metadata such as `branch · 2 shells` or `host · workspace`. */
@Composable
fun MetaText(text: String, modifier: Modifier = Modifier, color: Color = MottyColors.textSecondary) {
    Text(text, style = MottyType.meta, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** Row content laid out in a line with the usual small gaps. */
@Composable
fun InlineRow(modifier: Modifier = Modifier, gap: Dp = 6.dp, content: @Composable RowScope.() -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap), content = content)
}
