package dev.motty.ui.design

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A [MottySheet] that only closes through Back or its own buttons: no drag, no tap beside it.
 * For choices where a stray gesture must not pick an answer, such as the session picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockedSheet(onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false,
        shape = MottyShapes.sheet,
        containerColor = MottyColors.raised,
        contentColor = MottyColors.text,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        dragHandle = { GrabHandle(Modifier.padding(top = 12.dp, bottom = 16.dp)) },
        properties = ModalBottomSheetProperties(shouldDismissOnClickOutside = false),
        content = content,
    )
}

/**
 * Material's button as a small dark pill for actions inside a row or card, e.g. Enable, Test and
 * Disable per host; [contentColor] tints its text.
 */
@Composable
fun SmallButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = MottyColors.accent,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 38.dp),
        enabled = enabled,
        shape = MottyShapes.pill,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MottyColors.high,
            contentColor = contentColor,
            disabledContainerColor = MottyColors.card,
            disabledContentColor = MottyColors.textTertiary,
        ),
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}
