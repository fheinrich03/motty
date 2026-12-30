package dev.motty.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.AlertDialog

/** One button of a [MottyDialog]: green, or red when [destructive]. */
data class DialogAction(val text: String, val destructive: Boolean = false, val onClick: () -> Unit)

/**
 * Material's alert dialog in motty's colours: bold title, [content], then the actions on the
 * right, [confirm] last.
 */
@Composable
fun MottyDialog(
    title: String,
    onDismissRequest: () -> Unit,
    confirm: DialogAction,
    modifier: Modifier = Modifier,
    dismiss: DialogAction? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = { DialogButton(confirm) },
        modifier = modifier,
        dismissButton = if (dismiss != null) {
            { DialogButton(dismiss) }
        } else {
            null
        },
        title = { Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        },
        shape = MottyShapes.card,
        containerColor = MottyColors.raised,
        titleContentColor = MottyColors.text,
        textContentColor = MottyColors.textSecondary,
    )
}

/** Body text of a [MottyDialog]. */
@Composable
fun DialogText(text: String, mono: Boolean = false) {
    Text(
        text,
        color = MottyColors.textSecondary,
        style = if (mono) MottyType.meta else MottyType.rowSubtitle,
    )
}

@Composable
private fun DialogButton(action: DialogAction) {
    TextAction(action.text, action.onClick, color = if (action.destructive) MottyColors.destructive else MottyColors.accent)
}
