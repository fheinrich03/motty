package dev.motty.ui.common

import android.content.Context
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.motty.nav.Route
import dev.motty.nav.Status
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.LetterMark
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.SheetHeader

// Screen-level shorthands over dev.motty.ui.design, kept while the screens move to it directly.

@Composable
fun PreviewTag(modifier: Modifier = Modifier) = PreviewMarker(modifier)

/** Page frame for a route: its title and the preview marker for sample screens. */
@Composable
fun MottyScaffold(
    route: Route,
    onBack: (() -> Unit)?,
    title: String = route.title,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) = PageScaffold(
    title = title,
    onBack = onBack,
    preview = route.status == Status.PREVIEW,
    actions = actions,
    floatingActionButton = floatingActionButton,
    bottomBar = bottomBar,
    content = content,
)

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) =
    SectionLabel(text, modifier, trailing)

@Composable
fun SettingsGroup(modifier: Modifier = Modifier, footer: String? = null, content: @Composable ColumnScope.() -> Unit) =
    CardGroup(modifier, footer, content)

@Composable
fun GroupDivider() = RowDivider()

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    value: String? = null,
    @Suppress("UNUSED_PARAMETER") preview: Boolean = false,
    titleColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) = ListRow(
    title,
    modifier = modifier,
    icon = icon,
    subtitle = subtitle,
    value = value,
    titleColor = if (titleColor == Color.Unspecified) MottyColors.text else titleColor,
    onClick = onClick,
    trailing = trailing,
)

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) = dev.motty.ui.design.StatusDot(color, modifier, size)

@Composable
fun LetterAvatar(letters: String, container: Color, @Suppress("UNUSED_PARAMETER") content: Color, modifier: Modifier = Modifier, size: Dp = 28.dp) =
    LetterMark(letters, if (container == MottyColors.high) MottyColors.text else container, modifier, size)

@Composable
fun Chip(text: String, modifier: Modifier = Modifier, @Suppress("UNUSED_PARAMETER") icon: ImageVector? = null, @Suppress("UNUSED_PARAMETER") monospace: Boolean = true) =
    MetaText(text, modifier)

@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier, preview: Boolean = false, trailing: @Composable RowScope.() -> Unit = {}) =
    SheetHeader(text, modifier, preview, trailing)

fun toast(context: Context, text: String) = dev.motty.ui.design.toast(context, text)

fun previewToast(context: Context, action: String) = dev.motty.ui.design.previewToast(context, action)
