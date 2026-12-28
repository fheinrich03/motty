package dev.motty.tmux

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CompletableDeferred

/** Sessions found on the host, waiting for the user's pick. */
class TmuxPickerRequest(
    val hostLabel: String,
    val sessions: List<TmuxSession>,
) {
    /** The session to attach (new or existing), or null for a plain shell. */
    val answer = CompletableDeferred<String?>()
}

/** Pick a tmux session to attach, start a new one, or skip to a plain shell. */
@Composable
fun TmuxPickerDialog(request: TmuxPickerRequest, onAnswer: (String?) -> Unit) {
    var newName by remember { mutableStateOf(suggestName(request.sessions)) }
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("tmux on ${request.hostLabel}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // A plain scrolling column: dialogs measure intrinsics, which lazy lists do not support.
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    for (session in request.sessions) {
                        SessionRow(session) { onAnswer(session.name) }
                        HorizontalDivider()
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        newName, { newName = it },
                        label = { Text("New session") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    val name = TmuxCommands.newSessionName(newName)
                    TextButton(onClick = { onAnswer(name) }, enabled = TmuxCommands.isValidName(name)) { Text("Start") }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { onAnswer(null) }) { Text("Skip") } },
    )
}

@Composable
private fun SessionRow(session: TmuxSession, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(session.name, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleSmall)
            val windows = if (session.windows == 1) "1 window" else "${session.windows} windows"
            val active = DateUtils.getRelativeTimeSpanString(session.lastActivity * 1000)
            Text("$windows · active $active", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (session.attached > 0) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                Text("in use", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
}

private fun suggestName(sessions: List<TmuxSession>): String {
    val taken = sessions.map { it.name }.toSet()
    return generateSequence(1) { it + 1 }.map { if (it == 1) "motty" else "motty-$it" }.first { it !in taken }
}
