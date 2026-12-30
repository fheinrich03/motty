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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.Terminal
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
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.ui.agents.AgentAvatar
import dev.motty.ui.design.Badge
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Icon
import dev.motty.ui.design.LockedSheet
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.Text
import dev.motty.ui.design.TextAction
import dev.motty.ui.design.previewToast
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
@Composable
fun TmuxPickerDialog(request: TmuxPickerRequest, onAnswer: (String?) -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var newName by remember { mutableStateOf(suggestName(request.sessions)) }
    val tabs = listOf("Tmux", "Herdr", "Recent")
    // A stray swipe or tap beside the sheet must not pick a plain shell; Back and Skip do.
    LockedSheet(onDismissRequest = { onAnswer(null) }, modifier = Modifier.testTag("session-picker")) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SegmentPill(tabs.map { Segment(it) }, selected = tab, onSelect = { tab = it }, container = MottyColors.background)
                Spacer(Modifier.weight(1f))
                TextAction("Skip", { onAnswer(null) })
            }
            MetaText("on ${request.hostLabel}", Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when (tab) {
                    0 -> {
                        for (session in request.sessions) {
                            SessionRow(session) { onAnswer(session.name) }
                            RowDivider(inset = 20.dp)
                        }
                        val name = TmuxCommands.newSessionName(newName)
                        val valid = TmuxCommands.isValidName(name)
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilledField(
                                newName,
                                { newName = it },
                                Modifier.weight(1f),
                                placeholder = "New session",
                                mono = true,
                                container = MottyColors.high,
                            )
                            Spacer(Modifier.width(8.dp))
                            TextAction(
                                "Start",
                                { if (valid) onAnswer(name) },
                                color = if (valid) MottyColors.accent else MottyColors.textTertiary,
                            )
                        }
                    }
                    1 -> {
                        PreviewHint("herdr workspaces will be attached once the herdr integration lands.")
                        for (workspace in Features.picker.herdr(request.hostLabel)) {
                            PickerRow(
                                icon = { Icon(Icons.AutoMirrored.Outlined.ViewQuilt, contentDescription = null, tint = MottyColors.textSecondary) },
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
        PreviewMarker()
        Text(text, style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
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
            Text(title, style = MottyType.rowTitle, color = MottyColors.text)
            MetaText(subtitle)
        }
        if (badge != null) Badge(badge)
    }
}

@Composable
private fun SessionRow(session: TmuxSession, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Terminal, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(session.name, style = MottyType.meta.copy(fontSize = MottyType.rowTitle.fontSize), color = MottyColors.text)
            val windows = if (session.windows == 1) "1 window" else "${session.windows} windows"
            val active = DateUtils.getRelativeTimeSpanString(session.lastActivity * 1000)
            MetaText("$windows · active $active")
        }
        if (session.attached > 0) Badge("In use")
    }
}

private fun suggestName(sessions: List<TmuxSession>): String {
    val taken = sessions.map { it.name }.toSet()
    return generateSequence(1) { it + 1 }.map { if (it == 1) "motty" else "motty-$it" }.first { it !in taken }
}
