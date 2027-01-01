package dev.motty.ui.agents

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.motty.features.chat.Attachment
import dev.motty.features.chat.AttachmentSource
import dev.motty.features.chat.Attachments
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.Text

/**
 * A picked photo or file: an image as a square thumbnail, anything else as a chip with its name and
 * size. With [onRemove] a round button removes it (the composer); without, it is only shown (a
 * prompt on its way).
 */
@Composable
fun AttachmentTile(file: Attachment, modifier: Modifier = Modifier, side: Dp = 64.dp, onRemove: (() -> Unit)? = null) {
    val tile = modifier.testTag("attachment-tile").semantics { contentDescription = "Attachment ${file.name}" }
    Box(tile) {
        if (file.isImage) {
            ImageTile(file, side)
        } else {
            FileChip(file, side, removable = onRemove != null)
        }
        if (onRemove != null) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(2.dp).size(22.dp).clip(MottyShapes.pill).background(MottyColors.background.copy(alpha = 0.8f))
                    .clickable(onClick = onRemove).testTag("attachment-remove").semantics { contentDescription = "Remove ${file.name}" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Close, contentDescription = null, tint = MottyColors.text, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
private fun ImageTile(file: Attachment, side: Dp) {
    val context = LocalContext.current
    val sidePx = with(LocalDensity.current) { side.roundToPx() }
    val thumbnail by produceState<Bitmap?>(null, file.uri, sidePx) { value = AttachmentSource.thumbnail(context, file.uri, sidePx) }
    Box(Modifier.size(side).clip(MottyShapes.card).background(MottyColors.high), contentAlignment = Alignment.Center) {
        val bitmap = thumbnail
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(side))
        } else {
            Icon(Icons.Outlined.Image, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun FileChip(file: Attachment, height: Dp, removable: Boolean) {
    Row(
        Modifier.size(width = 168.dp, height = height.coerceAtMost(48.dp)).clip(MottyShapes.card).background(MottyColors.high)
            .padding(start = 10.dp, end = if (removable) 30.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.Description, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(20.dp))
        Column(Modifier.widthIn(max = 116.dp)) {
            Text(file.name, style = MottyType.meta, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (file.size >= 0) Text(Attachments.formatSize(file.size), style = MottyType.meta, color = MottyColors.textSecondary, maxLines = 1)
        }
    }
}
