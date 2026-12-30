package dev.motty.tmux

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.automirrored.filled.ViewQuilt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.ui.agents.AgentAvatar
import dev.motty.ui.common.PreviewTag
import dev.motty.ui.common.previewToast
import kotlinx.coroutines.CompletableDeferred

/** Sessions found on the host, waiting for the user's pick. */
class TmuxPickerRequest(
    val hostLabel: String,
    val sessions: List<TmuxSession>,
) {
    /** The session to attach (new or existing), or null for a plain shell. */
    val answer = CompletableDeferred<String?>()
}

/**
 * The session picker after connecting: tabs for tmux (real), herdr and recent project folders
 * (previews), and Skip or Back for a plain shell.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TmuxPickerDialog(request: TmuxPickerRequest, onAnswer: (String?) -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var newName by remember { mutableStateOf(suggestName(request.sessions)) }
    val tabs = listOf("Tmux", "Herdr", "Recent")
    ModalBottomSheet(
        onDismissRequest = { onAnswer(null) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // A stray swipe or tap beside the sheet must not pick a plain shell; Back and Skip do.
        sheetGesturesEnabled = false,
        properties = ModalBottomSheetProperties(shouldDismissOnClickOutside = false),
        modifier = Modifier.testTag("session-picker"),
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    tabs.forEachIndexed { index, label ->
                        SegmentedButton(
                            selected = tab == index,
                            onClick = { tab = index },
                            shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
                        ) { Text(label) }
                    }
                }
                TextButton(onClick = { onAnswer(null) }) {
                    Text("Skip")
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                }
            }
            Text(
                "on ${request.hostLabel}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when (tab) {
                    0 -> {
                        for (session in request.sessions) {
                            SessionRow(session) { onAnswer(session.name) }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        }
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                    1 -> {
                        PreviewHint("herdr workspaces will be attached once the herdr integration lands.")
                        for (workspace in Features.picker.herdr(request.hostLabel)) {
                            PickerRow(
                                icon = { Icon(Icons.AutoMirrored.Filled.ViewQuilt, contentDescription = null) },
                                title = workspace.name,
                                subtitle = workspace.session,
                                badge = if (workspace.focused) "Focused" else null,
                            ) { previewToast(context, "attach herdr workspace ${workspace.name}") }
                        }
                    }
                    else -> {
                        PreviewHint("Folders your agents worked in. Opens a new tmux session there.")
                        for (dir in Features.picker.recent(request.hostLabel)) {
                            PickerRow(
                                icon = { AgentAvatar(dir.agent, size = 24.dp) },
                                title = dir.name,
                                subtitle = "${dir.parent} · ${dir.ago}",
                                badge = null,
                            ) { previewToast(context, "open ${dir.parent}/${dir.name} in tmux") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewHint(text: String) {
    Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PreviewTag()
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PickerRow(icon: @Composable () -> Unit, title: String, subtitle: String, badge: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (badge != null) Badge(badge)
    }
}

@Composable
private fun Badge(text: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun SessionRow(session: TmuxSession, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Terminal, contentDescription = null)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(session.name, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleSmall)
            val windows = if (session.windows == 1) "1 window" else "${session.windows} windows"
            val active = DateUtils.getRelativeTimeSpanString(session.lastActivity * 1000)
            Text("$windows · active $active", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (session.attached > 0) Badge("In use")
    }
}

private fun suggestName(sessions: List<TmuxSession>): String {
    val taken = sessions.map { it.name }.toSet()
    return generateSequence(1) { it + 1 }.map { if (it == 1) "motty" else "motty-$it" }.first { it !in taken }
}
