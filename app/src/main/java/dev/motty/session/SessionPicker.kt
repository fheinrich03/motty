package dev.motty.session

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.herdr.HerdrCommands
import dev.motty.herdr.HerdrSession
import dev.motty.herdr.HerdrWorkspace
import dev.motty.tmux.TmuxCommands
import dev.motty.tmux.TmuxSession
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

/**
 * Sessions found on the host, waiting for the user's pick. A null list means that multiplexer is
 * not installed there; its tab is left out.
 */
class SessionPickerRequest(
    val hostLabel: String,
    val tmux: List<TmuxSession>?,
    val herdr: List<HerdrSession>?,
) {
    /** The session to attach (new or existing), or null for a plain shell. */
    val answer = CompletableDeferred<SessionTarget?>()
}

private enum class PickerTab(val label: String) { TMUX("Tmux"), HERDR("Herdr"), RECENT("Recent") }

/**
 * The session picker after connecting: a tab per installed multiplexer (tmux, herdr), recent
 * project folders (preview), and Skip or Back for a plain shell.
 */
@Composable
fun SessionPickerDialog(request: SessionPickerRequest, onAnswer: (SessionTarget?) -> Unit) {
    val tabs = remember(request) {
        listOfNotNull(PickerTab.TMUX.takeIf { request.tmux != null }, PickerTab.HERDR.takeIf { request.herdr != null }, PickerTab.RECENT)
    }
    // Open on the first multiplexer that has sessions.
    var tab by remember(request) {
        mutableStateOf(if (request.tmux.isNullOrEmpty() && !request.herdr.isNullOrEmpty()) PickerTab.HERDR else tabs.first())
    }
    // A stray swipe or tap beside the sheet must not pick a plain shell; Back and Skip do.
    LockedSheet(onDismissRequest = { onAnswer(null) }, modifier = Modifier.testTag("session-picker")) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SegmentPill(
                    tabs.map { Segment(it.label) },
                    selected = tabs.indexOf(tab),
                    onSelect = { tab = tabs[it] },
                    container = MottyColors.background,
                )
                Spacer(Modifier.weight(1f))
                TextAction("Skip", { onAnswer(null) })
            }
            MetaText("on ${request.hostLabel}", Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                when (tab) {
                    PickerTab.TMUX -> TmuxTab(request.tmux.orEmpty(), onAnswer)
                    PickerTab.HERDR -> HerdrTab(request.herdr.orEmpty(), onAnswer)
                    PickerTab.RECENT -> RecentTab(request.hostLabel)
                }
            }
        }
    }
}

@Composable
private fun TmuxTab(sessions: List<TmuxSession>, onAnswer: (SessionTarget?) -> Unit) {
    for (session in sessions) {
        val windows = if (session.windows == 1) "1 window" else "${session.windows} windows"
        val active = DateUtils.getRelativeTimeSpanString(session.lastActivity * 1000)
        SessionRow(
            Icons.Outlined.Terminal,
            title = session.name,
            meta = "$windows · active $active",
            badge = "In use".takeIf { session.attached > 0 },
        ) { onAnswer(SessionTarget.Tmux(session.name)) }
        RowDivider(inset = 20.dp)
    }
    NewSessionField(
        suggested = remember(sessions) { freeName(sessions.map { it.name }) },
        placeholder = "New session",
        normalize = TmuxCommands::newSessionName,
        isValid = TmuxCommands::isValidName,
    ) { onAnswer(SessionTarget.Tmux(it)) }
}

/** Like Moshi: a row per workspace with its session below; a session herdr did not list gets one row. */
@Composable
private fun HerdrTab(sessions: List<HerdrSession>, onAnswer: (SessionTarget?) -> Unit) {
    for (session in sessions) {
        if (session.workspaces.isEmpty()) {
            SessionRow(Icons.AutoMirrored.Outlined.ViewQuilt, title = session.name, meta = "herdr session", badge = null) {
                onAnswer(SessionTarget.Herdr(session.name))
            }
            RowDivider(inset = 20.dp)
        }
        for (workspace in session.workspaces) {
            SessionRow(
                Icons.AutoMirrored.Outlined.ViewQuilt,
                title = workspace.label,
                meta = workspaceMeta(session.name, workspace),
                badge = "Focused".takeIf { workspace.focused },
            ) { onAnswer(SessionTarget.Herdr(session.name, workspace = workspace.id)) }
            RowDivider(inset = 20.dp)
        }
    }
    NewSessionField(
        suggested = remember(sessions) { freeName(sessions.map { it.name }) },
        placeholder = "New herdr session",
        normalize = HerdrCommands::newSessionName,
        isValid = HerdrCommands::isValidSession,
    ) { onAnswer(SessionTarget.Herdr(it)) }
}

private fun workspaceMeta(session: String, workspace: HerdrWorkspace): String {
    val tabs = if (workspace.tabs == 1) "1 tab" else "${workspace.tabs} tabs"
    val status = workspace.agentStatus.takeIf { it == "working" || it == "blocked" || it == "done" }
    return listOfNotNull(session, tabs, status).joinToString(" · ")
}

@Composable
private fun RecentTab(hostLabel: String) {
    val context = LocalContext.current
    Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PreviewMarker()
        Text("Folders your agents worked in. Opens a new tmux session there.", style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
    }
    for (dir in Features.picker.recent(hostLabel)) {
        Row(
            Modifier.fillMaxWidth().clickable { previewToast(context, "open ${dir.parent}/${dir.name} in tmux") }.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AgentAvatar(dir.agent, size = 24.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(dir.name, style = MottyType.rowTitle, color = MottyColors.text)
                MetaText("${dir.parent} · ${dir.ago}")
            }
        }
    }
}

@Composable
private fun NewSessionField(
    suggested: String,
    placeholder: String,
    normalize: (String) -> String,
    isValid: (String) -> Boolean,
    onStart: (String) -> Unit,
) {
    var input by remember(suggested) { mutableStateOf(suggested) }
    val name = normalize(input)
    val valid = isValid(name)
    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledField(input, { input = it }, Modifier.weight(1f), placeholder = placeholder, mono = true, container = MottyColors.high)
        Spacer(Modifier.width(8.dp))
        TextAction(
            "Start",
            { if (valid) onStart(name) },
            color = if (valid) MottyColors.accent else MottyColors.textTertiary,
        )
    }
}

@Composable
private fun SessionRow(icon: ImageVector, title: String, meta: String, badge: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MottyType.meta.copy(fontSize = MottyType.rowTitle.fontSize), color = MottyColors.text)
            MetaText(meta)
        }
        if (badge != null) Badge(badge)
    }
}

private fun freeName(taken: List<String>): String =
    generateSequence(1) { it + 1 }.map { if (it == 1) "motty" else "motty-$it" }.first { it !in taken }
