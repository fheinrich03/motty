package dev.motty.ui.agents

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Terminal
import dev.motty.ui.design.Icon
import dev.motty.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.motty.data.AppSettings
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentSource
import dev.motty.features.agents.Ask
import dev.motty.features.agents.LiveRef
import dev.motty.features.agents.ago
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.InlineRow
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PillChip
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.PrimaryButton
import dev.motty.ui.design.RoundIconButton
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SecondaryButton
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.TextAction
import dev.motty.ui.design.previewToast
import dev.motty.ui.design.toast
import dev.motty.ui.voice.DictationBar
import dev.motty.ui.voice.DictationPrompts
import dev.motty.ui.voice.rememberDictation

/**
 * An agent's details, shown in a sheet over the inbox: where it runs, what it asks, its last reply,
 * its ids, and a reply box pinned to the bottom. [onTerminal] opens a real agent's tmux session.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentDetailContent(agentId: String, onTerminal: (Agent) -> Unit = {}, onChat: (Agent) -> Unit = {}) {
    val context = LocalContext.current
    val source = Features.sourceOf(agentId, context)
    val agent = source.agent(agentId)
    if (agent == null) {
        Text("This agent isn't running anymore.", color = MottyColors.textSecondary, modifier = Modifier.padding(24.dp))
        return
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.imePadding().testTag("agent-detail")) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                AgentAvatar(agent.kind, size = 28.dp)
                Spacer(Modifier.width(12.dp))
                Text(agent.title, style = MottyType.pageTitle, color = MottyColors.text, modifier = Modifier.weight(1f))
                if (agent.live == null) PreviewMarker()
            }
            FlowRow(
                Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Meta(Icons.Outlined.Folder, agent.project)
                Meta(Icons.Outlined.Dns, agent.host)
                if (agent.model.isNotEmpty()) Meta(Icons.Outlined.Build, agent.model)
                Meta(Icons.Outlined.Schedule, if (agent.minutesAgo < 1) "just now" else "${ago(agent.minutesAgo)} ago")
            }
            when (val ask = agent.ask) {
                is Ask.Approval -> Card {
                    Text(ask.action.uppercase(), style = MottyType.sectionLabel, color = MottyColors.attention)
                    Text(ask.command, style = MottyType.meta, color = MottyColors.text, modifier = Modifier.padding(vertical = 10.dp))
                    if (ask.answerable) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton("Deny", { source.deny(agent.id) }, Modifier.weight(1f).testTag("detail-deny"), contentColor = MottyColors.text)
                            PrimaryButton("Allow", { source.approve(agent.id) }, Modifier.weight(1f).testTag("detail-allow"))
                        }
                    } else {
                        Footnote("This agent takes its answer only in the terminal.")
                        PrimaryButton("Open in terminal", { onTerminal(agent) }, Modifier.fillMaxWidth().padding(top = 10.dp))
                    }
                }
                is Ask.Question -> Card {
                    Text("QUESTION", style = MottyType.sectionLabel, color = MottyColors.attention)
                    Text(ask.question, style = MottyType.rowTitle, color = MottyColors.text, modifier = Modifier.padding(vertical = 10.dp))
                    if (ask.options.isEmpty()) {
                        MetaText("Answer below, or open the terminal for a choice.")
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (option in ask.options) PillChip(option, selected = false, onClick = { source.answer(agent.id, option) })
                        }
                    }
                }
                null -> Unit
            }
            if (agent.lastReply.isNotBlank()) Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Last reply", style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text, modifier = Modifier.weight(1f))
                    HeaderIconButton(Icons.AutoMirrored.Outlined.VolumeUp, "Read aloud", { previewToast(context, "read the reply aloud") }, tint = MottyColors.textSecondary)
                }
                Text(
                    agent.lastReply,
                    style = MottyType.meta.copy(fontSize = MottyType.rowTitle.fontSize, lineHeight = MottyType.rowTitle.lineHeight),
                    color = MottyColors.text,
                    maxLines = if (expanded) Int.MAX_VALUE else 6,
                )
                TextAction(if (expanded) "Show less" else "Show more", { expanded = !expanded }, Modifier.padding(top = 6.dp))
            }
            SectionLabel("Details")
            val live = agent.live
            if (live != null) {
                LiveDetails(agent, live, onTerminal, onChat)
            } else CardGroup {
                ListRow("tmux session", value = agent.host + "-main")
                RowDivider()
                ListRow("Workspace", value = agent.project)
                RowDivider()
                ListRow(
                    "Session ID",
                    value = "sample-${agent.id}",
                    trailing = {
                        Icon(
                            Icons.Outlined.ContentCopy,
                            contentDescription = "Copy session ID",
                            tint = MottyColors.textSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("session id", "sample-${agent.id}"))
                        toast(context, "Copied (sample id)")
                    },
                )
            }
            Spacer(Modifier.size(16.dp))
        }
        ReplyBar(agent)
    }
}

/** Where a real agent runs, its session id to copy, and the way into its terminal. */
@Composable
private fun LiveDetails(agent: Agent, live: LiveRef, onTerminal: (Agent) -> Unit, onChat: (Agent) -> Unit) {
    val context = LocalContext.current
    CardGroup {
        val herdr = live.herdr
        if (herdr != null) {
            ListRow("herdr session", value = herdr.session)
            RowDivider()
            ListRow("Workspace, tab and pane", value = "${herdr.workspace} · ${herdr.tab} · ${herdr.pane}")
        } else {
            ListRow("tmux session", value = live.tmuxSession)
            RowDivider()
            ListRow("Window and pane", value = "${live.window} · ${live.pane}")
        }
        live.cwd?.let { cwd ->
            RowDivider()
            ListRow("Directory", value = cwd)
        }
        live.sessionId?.let { id ->
            RowDivider()
            ListRow(
                "Session ID",
                value = id,
                trailing = {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy session ID", tint = MottyColors.textSecondary, modifier = Modifier.size(20.dp))
                },
                onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("session id", id))
                    toast(context, "Copied session ID")
                },
            )
        }
    }
    CardGroup(Modifier.padding(top = 12.dp)) {
        ListRow(
            "Open in terminal",
            icon = Icons.Outlined.Terminal,
            iconTint = MottyColors.accent,
            onClick = { onTerminal(agent) },
            modifier = Modifier.testTag("detail-open"),
        )
        if (agent.kind == AgentKind.CLAUDE) {
            RowDivider()
            ListRow(
                "Open in Chat View",
                icon = Icons.AutoMirrored.Outlined.Chat,
                iconTint = MottyColors.accent,
                onClick = { onChat(agent) },
                modifier = Modifier.testTag("detail-chat"),
            )
        }
    }
}

@Composable
private fun Meta(icon: ImageVector, text: String) {
    InlineRow(gap = 6.dp) {
        Icon(icon, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(16.dp))
        MetaText(text, color = MottyColors.text)
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    CardGroup(Modifier.padding(vertical = 6.dp)) {
        Column(Modifier.padding(18.dp)) { content() }
    }
}

/** The reply field as a pill with the dictation button beside it. */
@Composable
private fun ReplyBar(agent: Agent) {
    val context = LocalContext.current
    var reply by rememberSaveable { mutableStateOf("") }
    val dictation = rememberDictation("reply:${agent.id}") { heard ->
        reply = if (reply.isBlank()) heard else reply.trimEnd() + " " + heard
        if (AppSettings.voiceAutoSend.value) {
            send(Features.sourceOf(agent.id, context), agent, reply)
            reply = ""
        }
    }
    DictationPrompts(dictation)
    if (dictation.active) DictationBar(dictation)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledField(
            value = reply,
            onValueChange = { reply = it },
            placeholder = "Reply to ${agent.title}",
            leading = Icons.AutoMirrored.Outlined.Reply,
            shape = MottyShapes.pill,
            container = MottyColors.card,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        RoundIconButton(
            if (reply.isBlank()) Icons.Outlined.Mic else Icons.AutoMirrored.Outlined.Send,
            if (reply.isBlank()) "Dictate" else "Send",
            onClick = {
                if (reply.isBlank()) {
                    dictation.start()
                } else {
                    send(Features.sourceOf(agent.id, context), agent, reply)
                    reply = ""
                }
            },
            size = 52.dp,
            iconSize = 24.dp,
        )
    }
}

private fun send(source: AgentSource, agent: Agent, text: String) {
    if (text.isBlank()) return
    if (agent.ask is Ask.Question) source.answer(agent.id, text) else source.reply(agent.id, text)
}
