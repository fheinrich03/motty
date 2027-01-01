package dev.motty.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Difference
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.motty.jump.LocalJumpToSession
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.Text

/** Which of the two views of a session the top bar sits on. */
enum class SessionView { TERMINAL, CHAT }

/** One entry of the top bar's overflow menu. */
class BarMenuItem(val text: String, val icon: ImageVector, val onClick: () -> Unit)

/**
 * The bar above Terminal View and Chat View, identical in both so switching views changes nothing
 * but the content under it: back, the session's title with a small type label, the Chat/Terminal
 * toggle (only when [onSwitchView] is set, i.e. the session has Claude Code), Diff, Web preview and
 * an overflow menu. A drag down on the bar goes back as well. Where the app offers the jump dialog
 * ([LocalJumpToSession]) the bar has a button for it and a drag up opens it too; the bar is no
 * terminal input, so the gesture never reaches the host.
 */
@Composable
fun SessionTopBar(
    title: String,
    label: String,
    current: SessionView,
    onBack: () -> Unit,
    onSwitchView: (() -> Unit)?,
    onOpenCode: () -> Unit,
    onOpenPreview: () -> Unit,
    menu: List<BarMenuItem>,
    modifier: Modifier = Modifier,
    titleTag: String = "session-title",
    dimmed: Boolean = false,
) {
    var dragged by remember { mutableFloatStateOf(0f) }
    val jump = LocalJumpToSession.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(MottyShapes.pill)
            .background(MottyColors.raised)
            .heightIn(min = BAR_HEIGHT)
            .padding(horizontal = 4.dp)
            .testTag("session-top-bar")
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta -> dragged += delta },
                onDragStarted = { dragged = 0f },
                onDragStopped = {
                    if (dragged > BACK_DRAG_PX) onBack() else if (dragged < -BACK_DRAG_PX) jump?.invoke()
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderIconButton(
            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            "Back",
            onBack,
            Modifier.testTag("session-back"),
            size = BUTTON_SIZE,
            iconSize = ICON_SIZE,
        )
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            Text(
                title,
                style = MottyType.rowTitle,
                color = if (dimmed) MottyColors.textSecondary else MottyColors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(titleTag),
            )
            Text(
                label,
                style = MottyType.meta,
                color = MottyColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("session-label"),
            )
        }
        if (onSwitchView != null) {
            ViewToggle(current, onSwitchView)
        }
        if (jump != null) {
            HeaderIconButton(
                Icons.Outlined.Search,
                "Jump to…",
                jump,
                Modifier.testTag("session-jump"),
                size = BUTTON_SIZE,
                iconSize = ICON_SIZE,
            )
        }
        HeaderIconButton(
            Icons.Outlined.Difference,
            "Diff",
            onOpenCode,
            Modifier.testTag("session-diff"),
            tint = MottyColors.diff,
            size = BUTTON_SIZE,
            iconSize = ICON_SIZE,
        )
        HeaderIconButton(
            Icons.Outlined.Language,
            "Web preview",
            onOpenPreview,
            Modifier.testTag("session-web-preview"),
            tint = MottyColors.compass,
            size = BUTTON_SIZE,
            iconSize = ICON_SIZE,
        )
        if (menu.isNotEmpty()) {
            OverflowMenu(menu)
        }
    }
}

/** Chat View and Terminal as two segments; the one not selected switches to its view. */
@Composable
private fun ViewToggle(current: SessionView, onSwitchView: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 4.dp).clip(CircleShape).background(MottyColors.card).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToggleSegment(Icons.AutoMirrored.Outlined.Chat, "Chat View", "session-view-chat", current == SessionView.CHAT, onSwitchView)
        ToggleSegment(Icons.Outlined.Terminal, "Terminal", "session-view-terminal", current == SessionView.TERMINAL, onSwitchView)
    }
}

@Composable
private fun ToggleSegment(icon: ImageVector, label: String, tag: String, selected: Boolean, onSwitchView: () -> Unit) {
    Box(
        Modifier
            .size(SEGMENT_SIZE)
            .clip(CircleShape)
            .background(if (selected) MottyColors.accent else MottyColors.card)
            .selectable(selected = selected, role = Role.Tab, onClick = { if (!selected) onSwitchView() })
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (selected) MottyColors.onAccent else MottyColors.text, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun OverflowMenu(items: List<BarMenuItem>) {
    var open by remember { mutableStateOf(false) }
    Box {
        HeaderIconButton(
            Icons.Filled.MoreVert,
            "More",
            { open = true },
            Modifier.testTag("session-overflow"),
            size = BUTTON_SIZE,
            iconSize = ICON_SIZE,
        )
        PopoverMenu(expanded = open, onDismissRequest = { open = false }) {
            for (item in items) {
                PopoverItem(item.text, onClick = {
                    open = false
                    item.onClick()
                }, icon = item.icon)
            }
        }
    }
}

private val BAR_HEIGHT = 48.dp
private val BUTTON_SIZE = 38.dp
private val ICON_SIZE = 22.dp
private val SEGMENT_SIZE = 32.dp

/** How far the bar must be dragged down to go back, or up to jump. */
private const val BACK_DRAG_PX = 120f
