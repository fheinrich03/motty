package dev.motty.ui.design

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The short grey bar at the top of every sheet. */
@Composable
fun GrabHandle(modifier: Modifier = Modifier) {
    Box(modifier.size(width = 40.dp, height = 5.dp).clip(MottyShapes.pill).background(Color(0xFF5A5E63)))
}

/** Sheet state for [MottySheet]; [fullHeight] opens it fully instead of half way first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberMottySheetState(fullHeight: Boolean = true): SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = fullHeight)

/**
 * A bottom sheet in motty's style: raised dark grey, large top corners, a grab handle. Material's
 * sheet underneath, so drag and Back behave as usual.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MottySheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    sheetGesturesEnabled: Boolean = true,
    properties: ModalBottomSheetProperties = ModalBottomSheetProperties(),
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        sheetGesturesEnabled = sheetGesturesEnabled,
        shape = MottyShapes.sheet,
        containerColor = MottyColors.raised,
        contentColor = MottyColors.text,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        dragHandle = { GrabHandle(Modifier.padding(top = 12.dp, bottom = 16.dp)) },
        properties = properties,
        content = content,
    )
}

/** A sheet's bold title, with optional actions on the right. */
@Composable
fun SheetHeader(text: String, modifier: Modifier = Modifier, preview: Boolean = false, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MottyType.pageTitle, color = MottyColors.text)
        if (preview) {
            Spacer(Modifier.width(8.dp))
            PreviewMarker()
        }
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/**
 * Counts open popover menus. While one is open the main content is blurred and dimmed behind it,
 * like the long-press menus in motty's reference design.
 */
object Backdrop {
    var openMenus by mutableIntStateOf(0)
        private set

    internal fun opened() {
        openMenus++
    }

    internal fun closed() {
        openMenus--
    }
}

/** Blurs and dims the content it is applied to while a [PopoverMenu] is open. */
fun Modifier.popoverBackdrop(): Modifier = if (Backdrop.openMenus > 0) {
    blur(14.dp).drawWithContent {
        drawContent()
        drawRect(Color.Black.copy(alpha = 0.55f))
    }
} else {
    this
}

/**
 * An anchored long-press menu: a dark rounded card next to what was pressed, the label on the left
 * and a line icon on the right of each item, groups split by [PopoverGap], the destructive item red
 * and last. Place it in a Box with the anchor, like a dropdown.
 */
@Composable
fun PopoverMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 6.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    if (expanded) {
        DisposableEffect(Unit) {
            Backdrop.opened()
            onDispose { Backdrop.closed() }
        }
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = 250.dp),
        offset = offset,
        shape = MottyShapes.card,
        containerColor = MottyColors.raised,
        tonalElevation = 0.dp,
        shadowElevation = 16.dp,
        content = content,
    )
}

/** One item of a [PopoverMenu]. [submenu] shows a chevron after the icon. */
@Composable
fun PopoverItem(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    destructive: Boolean = false,
    submenu: Boolean = false,
    leading: ImageVector? = null,
) {
    val color = if (destructive) MottyColors.destructive else MottyColors.text
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
        }
        Text(text, color = color, fontSize = 17.sp, modifier = Modifier.weight(1f))
        if (icon != null) {
            Spacer(Modifier.width(16.dp))
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        }
        if (submenu) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MottyColors.textSecondary)
    }
}

/** The title row of a submenu, with a chevron back to the parent menu. */
@Composable
fun PopoverBack(text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Back", tint = MottyColors.text)
        Spacer(Modifier.width(8.dp))
        Text(text, color = MottyColors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
    PopoverGap()
}

/** Small grey caption inside a menu, e.g. "Recently closed". */
@Composable
fun PopoverCaption(text: String) {
    Text(text, color = MottyColors.textSecondary, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
}

/** Hairline between items of one group. */
@Composable
fun PopoverDivider() = HorizontalDivider(thickness = 1.dp, color = MottyColors.separator)

/** The thick gap between two groups of a menu. */
@Composable
fun PopoverGap() = Box(Modifier.fillMaxWidth().height(7.dp).background(Color.Black.copy(alpha = 0.45f)))

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

/** What a sample action would do; shown as a toast that starts with "Preview:". */
fun previewToast(context: Context, action: String) = toast(context, "Preview: $action")
