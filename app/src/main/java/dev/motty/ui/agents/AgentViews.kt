package dev.motty.ui.agents

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Handshake
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import dev.motty.ui.design.Icon
import dev.motty.ui.design.NOT_ACTIVE
import dev.motty.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.motty.R
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.agents.HerdrSpace
import dev.motty.features.agents.ago
import dev.motty.features.usage.UsageAccount
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.InlineRow
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyDialog
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.ProgressRing
import dev.motty.ui.design.RoundIconButton
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Spinner
import dev.motty.ui.design.StatusDot
import dev.motty.ui.design.toast
import dev.motty.ui.voice.DictationBar
import dev.motty.ui.voice.DictationPrompts
import dev.motty.ui.voice.rememberDictation

/** The agent's product icon on a tile in its colour (sources in THIRD_PARTY_NOTICES.md). */
@Composable
fun AgentAvatar(kind: AgentKind, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    AgentTile(ImageVector.vectorResource(kind.icon()), kind.label, kind.color(), modifier.testTag("agent-icon-${kind.name}"), size)
}

/**
 * The icon for an agent named as herdr or motty-host name it ("claude", "codex", "opencode"),
 * or a generic robot for any other agent.
 */
@Composable
fun AgentAvatar(name: String, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val kind = agentKindOf(name)
    if (kind != null) {
        AgentAvatar(kind, modifier, size)
    } else {
        AgentTile(Icons.Outlined.SmartToy, name, MottyColors.textSecondary, modifier.testTag("agent-icon-other"), size)
    }
}

/** The agent kind herdr or motty-host mean by [name], if motty has an icon for it. */
fun agentKindOf(name: String): AgentKind? {
    val lower = name.lowercase()
    return when {
        lower.startsWith("claude") -> AgentKind.CLAUDE
        lower.startsWith("codex") -> AgentKind.CODEX
        lower.startsWith("opencode") -> AgentKind.OPENCODE
        else -> null
    }
}

@Composable
private fun AgentTile(icon: ImageVector, label: String, color: Color, modifier: Modifier, size: Dp) {
    Box(modifier.size(size).clip(MottyShapes.small).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(size * 0.68f))
    }
}

fun AgentKind.icon(): Int = when (this) {
    AgentKind.CLAUDE -> R.drawable.ic_agent_claude_code
    AgentKind.CODEX -> R.drawable.ic_agent_codex
    AgentKind.OPENCODE -> R.drawable.ic_agent_opencode
}

fun AgentKind.color(): Color = when (this) {
    AgentKind.CLAUDE -> MottyColors.agentClaude
    AgentKind.CODEX -> MottyColors.agentCodex
    AgentKind.OPENCODE -> MottyColors.agentOpencode
}

fun AgentState.color(): Color = when (this) {
    AgentState.NEEDS_YOU -> MottyColors.attention
    AgentState.WORKING -> MottyColors.busy
    AgentState.DONE -> MottyColors.ok
    AgentState.IDLE -> MottyColors.idle
}

/** A small green spinner while the agent works, a dot otherwise. */
@Composable
fun AgentStateIndicator(state: AgentState, modifier: Modifier = Modifier) {
    if (state == AgentState.WORKING) {
        Spinner(modifier, color = state.color())
    } else {
        StatusDot(state.color(), modifier)
    }
}

/** A server glyph in the host's colour followed by `host · workspace`. */
@Composable
fun HostLine(host: String, rest: String?, modifier: Modifier = Modifier) {
    InlineRow(modifier, gap = 6.dp) {
        Icon(Icons.Outlined.Dns, contentDescription = null, tint = MottyColors.host(host), modifier = Modifier.size(15.dp))
        MetaText(listOfNotNull(host, rest).joinToString(" · "))
    }
}

/**
 * An inbox row: agent mark, title, `host · workspace` under it, time and state on the right.
 * A pending approval adds the command with Deny and Allow. Long-press opens [AgentPopover].
 * [onTerminal] opens a real agent's tmux session.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AgentRow(
    agent: Agent,
    onOpen: () -> Unit,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier,
    onReply: (Agent) -> Unit = {},
    onTerminal: (Agent) -> Unit = {},
    subagent: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .testTag("agent-${agent.id}"),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                // A worker's agent is one step in, with the └ of the terminal tree in front.
                if (subagent) {
                    Text(HerdrSpace.WORKER_MARK, fontSize = 18.sp, color = MottyColors.textSecondary, modifier = Modifier.width(SUBAGENT_INDENT).testTag("agent-mark-${agent.id}"))
                }
                AgentAvatar(agent.kind, Modifier.padding(top = 2.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    InlineRow {
                        Text(
                            agent.title,
                            style = MottyType.rowTitle,
                            color = MottyColors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (agent.chief) Icon(Icons.Filled.EmojiEvents, "Chief", Modifier.size(16.dp), tint = MottyColors.attention)
                        if (agent.muted) Icon(Icons.Filled.NotificationsOff, "Muted", Modifier.size(14.dp), tint = MottyColors.textSecondary)
                    }
                    HostLine(agent.host, agent.project, Modifier.padding(top = 3.dp))
                }
                Column(horizontalAlignment = Alignment.End) {
                    MetaText(ago(agent.minutesAgo))
                    Spacer(Modifier.size(8.dp))
                    AgentStateIndicator(agent.state)
                }
            }
            when (val ask = agent.ask) {
                is Ask.Approval -> ApprovalStrip(ask, onApprove, onDeny, Modifier.padding(start = 34.dp + if (subagent) SUBAGENT_INDENT else 0.dp, top = 8.dp), onTerminal = { onTerminal(agent) })
                is Ask.Question -> Text(
                    ask.question,
                    style = MottyType.rowSubtitle,
                    color = MottyColors.attention,
                    modifier = Modifier.padding(start = 34.dp + if (subagent) SUBAGENT_INDENT else 0.dp, top = 6.dp),
                )
                null -> Unit
            }
        }
        AgentPopover(agent, expanded = menu, onDismiss = { menu = false }, onReply = onReply, onTerminal = onTerminal)
    }
}

private val SUBAGENT_INDENT = 22.dp

/**
 * The command an agent wants to run, with Deny (✕) and Allow (✓); one that can only be answered
 * in the terminal gets a terminal button instead.
 */
@Composable
fun ApprovalStrip(ask: Ask.Approval, onApprove: () -> Unit, onDeny: () -> Unit, modifier: Modifier = Modifier, onTerminal: () -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).clip(MottyShapes.small).background(MottyColors.card).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(ask.action, style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
            Text(ask.command, style = MottyType.meta, color = MottyColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (ask.answerable) {
            RoundIconButton(Icons.Filled.Close, "Deny", onDeny, container = MottyColors.high)
            RoundIconButton(Icons.Filled.Check, "Allow", onApprove, container = MottyColors.accent, tint = MottyColors.onAccent)
        } else {
            RoundIconButton(Icons.Outlined.Terminal, "Answer in the terminal", onTerminal, container = MottyColors.high)
        }
    }
}

/** How the inbox is grouped: by status (the Home inbox) or by host or project (the Inbox page). */
enum class InboxGrouping(val label: String) { STATUS("Status"), HOST("Host"), PROJECT("Project") }

/** Inbox sections for a lazy list: Needs you, Working, Done, Idle (collapsible), Archived. */
fun LazyListScope.inboxItems(
    agents: List<Agent>,
    grouping: InboxGrouping,
    showArchived: Boolean,
    idleExpanded: Boolean,
    onToggleIdle: () -> Unit,
    onOpen: (Agent) -> Unit,
    onApprove: (Agent) -> Unit,
    onDeny: (Agent) -> Unit,
    onReply: (Agent) -> Unit,
    onTerminal: (Agent) -> Unit = {},
    /** Whether an agent works in a worker's workspace; those rows get the └. */
    subagent: (Agent) -> Boolean = { false },
) {
    val active = agents.filterNot { it.archived }
    fun rows(list: List<Agent>, keyPrefix: String) {
        items(list, key = { "$keyPrefix-${it.id}" }) { agent ->
            AgentRow(agent, { onOpen(agent) }, { onApprove(agent) }, { onDeny(agent) }, onReply = onReply, onTerminal = onTerminal, subagent = subagent(agent))
        }
    }
    when (grouping) {
        InboxGrouping.STATUS -> for (state in AgentState.entries) {
            val list = active.filter { it.state == state }
            if (list.isEmpty()) continue
            val collapsible = state == AgentState.IDLE
            item(key = "header-$state") {
                SectionLabel(
                    state.label,
                    Modifier.then(if (collapsible) Modifier.clickable(onClick = onToggleIdle) else Modifier),
                ) {
                    Text(
                        list.size.toString(),
                        style = MottyType.sectionLabel,
                        color = if (state == AgentState.NEEDS_YOU) MottyColors.attention else MottyColors.textSecondary,
                    )
                    if (collapsible) {
                        Icon(
                            if (idleExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (idleExpanded) "Collapse idle" else "Expand idle",
                            tint = MottyColors.textSecondary,
                            modifier = Modifier.padding(start = 4.dp).size(18.dp),
                        )
                    }
                }
            }
            if (!collapsible || idleExpanded) rows(list, state.name)
        }
        InboxGrouping.HOST, InboxGrouping.PROJECT -> {
            val groups = active.groupBy { if (grouping == InboxGrouping.HOST) it.host else it.project }
            for ((name, list) in groups) {
                item(key = "header-$name") { SectionLabel(name) }
                rows(list.sortedBy { it.state.ordinal }, name)
            }
        }
    }
    val archived = agents.filter { it.archived }
    if (showArchived && archived.isNotEmpty()) {
        item(key = "header-archived") { SectionLabel("Archived") }
        rows(archived, "archived")
    }
}

/**
 * The long-press menu of an agent, anchored to its row: reply, open, mute, Chief; pane actions;
 * copy ids; close. For a real agent reply, open and the ids are real, the rest are previews; for
 * a sample agent all of it is.
 */
@Composable
fun AgentPopover(agent: Agent, expanded: Boolean, onDismiss: () -> Unit, onReply: (Agent) -> Unit, onTerminal: (Agent) -> Unit = {}) {
    val context = LocalContext.current
    val agents = Features.sourceOf(agent.id, context)
    val live = agent.live
    fun done(text: String? = null) {
        onDismiss()
        text?.let { toast(context, it) }
    }
    fun copy(label: String, value: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, value))
        done(if (live != null) "Copied $label" else "Copied (sample id)")
    }
    // For a real agent only reply, open, close and the ids work yet.
    val inactive = live != null
    var confirmClose by remember { mutableStateOf(false) }
    PopoverMenu(expanded = expanded, onDismissRequest = onDismiss) {
        PopoverItem("Reply", { onDismiss(); onReply(agent) }, Icons.AutoMirrored.Outlined.Reply)
        if (live != null) PopoverItem("Open in terminal", { onDismiss(); onTerminal(agent) }, Icons.Outlined.Terminal)
        if (agent.muted) {
            PopoverItem("Unmute notifications", { agents.setMuted(agent.id, false); done() }, Icons.Outlined.Notifications, inactive = inactive)
        } else {
            PopoverItem("Mute notifications", { agents.setMuted(agent.id, true); done() }, Icons.Outlined.NotificationsOff, inactive = inactive)
        }
        if (agent.chief) {
            PopoverItem("Remove Chief", { agents.setChief(agent.id, false); done() }, Icons.Outlined.EmojiEvents, inactive = inactive)
        } else {
            PopoverItem("Make Chief", { agents.setChief(agent.id, true); done(if (inactive) null else "${agent.title} is Chief") }, Icons.Outlined.EmojiEvents, inactive = inactive)
        }
        PopoverGap()
        PopoverItem("New pane", { done("$NOT_ACTIVE: open a new pane next to this agent") }, Icons.Outlined.Add, inactive = true)
        PopoverItem("Rename…", { agents.rename(agent.id, agent.title + " (renamed)"); done() }, Icons.Outlined.Edit, inactive = inactive)
        PopoverItem("Hand off…", { done("$NOT_ACTIVE: hand the task to another agent") }, Icons.Outlined.Handshake, inactive = true)
        PopoverItem("Move to…", { done("$NOT_ACTIVE: move to another workspace") }, Icons.AutoMirrored.Outlined.DriveFileMove, inactive = true)
        PopoverGap()
        if (live == null) {
            PopoverItem("Copy session ID", { copy("session id", "sample-${agent.id}") }, Icons.Outlined.Tag)
            PopoverItem("Copy tmux ID", { copy("tmux id", "${agent.project}:1.0") }, Icons.Outlined.Tag)
        } else {
            live.sessionId?.let { id -> PopoverItem("Copy session ID", { copy("session ID", id) }, Icons.Outlined.Tag) }
            if (live.herdr != null) {
                PopoverItem("Copy herdr pane ID", { copy("herdr pane ID", live.pane) }, Icons.Outlined.Tag)
            } else {
                PopoverItem("Copy tmux ID", { copy("tmux pane ID", live.pane) }, Icons.Outlined.Tag)
            }
        }
        PopoverGap()
        PopoverItem("Close agent", { if (live != null) { onDismiss(); confirmClose = true } else { agents.close(agent.id); done() } }, Icons.Filled.Close, destructive = true)
    }
    if (confirmClose && live != null) {
        val where = live.herdr?.let { "herdr session ${it.session}" } ?: "tmux session ${live.tmuxSession}"
        MottyDialog(
            title = "Close agent \u201c${agent.title}\u201d?",
            onDismissRequest = { confirmClose = false },
            confirm = DialogAction("Close", destructive = true) { confirmClose = false; agents.close(agent.id) },
            dismiss = DialogAction("Cancel") { confirmClose = false },
            modifier = Modifier.testTag("space-confirm"),
        ) {
            DialogText("Closes pane ${live.pane} in $where. ${agent.kind.label} stops and whatever it is doing ends.")
        }
    }
}

/** A floating card to answer an agent without opening it: title, message field, dictation. */
@Composable
fun ReplyDialog(agent: Agent, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    val dictation = rememberDictation("reply-dialog:${agent.id}") { heard ->
        text = if (text.isBlank()) heard else text.trimEnd() + " " + heard
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(MottyShapes.card).background(MottyColors.raised).padding(18.dp).testTag("reply-dialog"),
        ) {
            Text("Reply to ${agent.title}", style = MottyType.rowTitle.copy(fontSize = 18.sp), color = MottyColors.text)
            Spacer(Modifier.size(14.dp))
            DictationPrompts(dictation)
            if (dictation.active) DictationBar(dictation, container = MottyColors.high)
            FilledField(
                value = text,
                onValueChange = { text = it },
                placeholder = "Message",
                singleLine = false,
                minLines = 3,
                mono = true,
                container = MottyColors.high,
                trailing = {
                    Icon(
                        Icons.Outlined.Mic,
                        contentDescription = "Dictate",
                        tint = MottyColors.text,
                        modifier = Modifier.clip(CircleShape).clickable { dictation.start() },
                    )
                },
            )
            if (text.isNotBlank()) {
                Spacer(Modifier.size(12.dp))
                Text(
                    "Send",
                    color = MottyColors.accent,
                    style = MottyType.rowTitle,
                    modifier = Modifier.align(Alignment.End).clickable {
                        val source = Features.sourceOf(agent.id, context)
                        if (agent.ask is Ask.Question) source.answer(agent.id, text) else source.reply(agent.id, text)
                        onDismiss()
                    },
                )
            }
        }
    }
}

/** Material's progress ring in the bottom-left corner, showing the busiest usage window; tap opens the usage sheet. */
@Composable
fun UsageRing(accounts: List<UsageAccount>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val percent = accounts.flatMap { it.windows }.maxOfOrNull { it.percent } ?: 0
    Box(
        modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(MottyColors.card)
            .clickable(onClick = onClick)
            .testTag("usage-pill"),
        contentAlignment = Alignment.Center,
    ) {
        ProgressRing(percent / 100f, size = 24.dp, color = MottyColors.agentClaude)
    }
}
