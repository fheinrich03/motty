package dev.motty.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

const val PREVIEW_TAG = "preview-tag"

/**
 * Marks a screen whose data is a sample, not read from a host yet: a small grey dot next to the
 * title. Settings › Preview features lists every such screen.
 */
@Composable
fun PreviewMarker(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(6.dp)
            .background(MottyColors.textTertiary, CircleShape)
            .testTag(PREVIEW_TAG)
            .semantics { contentDescription = "Preview" },
    )
}

/**
 * Marks a setting, button or menu item that has no effect yet: a small grey "Not active yet" pill.
 * With [partly], a page or group where only some entries work says "Partly active" instead.
 * Settings › Help › Preview features lists every page that carries it.
 */
@Composable
fun NotActiveLabel(modifier: Modifier = Modifier, partly: Boolean = false) {
    Text(
        if (partly) PARTLY_ACTIVE else NOT_ACTIVE,
        style = MottyType.meta.copy(fontSize = 11.sp),
        color = MottyColors.textSecondary,
        maxLines = 1,
        modifier = modifier
            .clip(MottyShapes.pill)
            .background(MottyColors.high)
            .padding(horizontal = 7.dp, vertical = 1.dp)
            .testTag(if (partly) PARTLY_ACTIVE_TAG else PREVIEW_TAG),
    )
}

const val NOT_ACTIVE = "Not active yet"
const val PARTLY_ACTIVE = "Partly active"
const val PARTLY_ACTIVE_TAG = "partly-active-tag"

/** Material's top app bar as a page's top row: Back, the title in large type, and actions on the right. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageHeader(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    title,
                    style = MottyType.pageTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (preview) PreviewMarker()
            }
        },
        modifier = modifier,
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MottyColors.background,
            scrolledContainerColor = MottyColors.background,
            titleContentColor = MottyColors.text,
            navigationIconContentColor = MottyColors.text,
            actionIconContentColor = MottyColors.text,
        ),
    )
}

/** A full-screen page on the black background, with [PageHeader] on top. */
@Composable
fun PageScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MottyColors.background,
        contentColor = MottyColors.text,
        topBar = { PageHeader(title, onBack, preview = preview, actions = actions) },
        floatingActionButton = floatingActionButton,
        bottomBar = bottomBar,
        content = content,
    )
}
