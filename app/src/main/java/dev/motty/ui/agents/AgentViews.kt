package dev.motty.ui.agents

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.agents.ago
import dev.motty.features.usage.UsageAccount
import dev.motty.ui.common.Chip
import dev.motty.ui.common.LetterAvatar
import dev.motty.ui.common.SectionHeader
import dev.motty.ui.common.StatusDot
import dev.motty.ui.theme.StatusColors

/** Letter avatar per agent kind, in theme containers instead of vendor logos. */
@Composable
fun AgentAvatar(kind: AgentKind, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 28.dp) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (kind) {
        AgentKind.CLAUDE -> scheme.primaryContainer to scheme.onPrimaryContainer
        AgentKind.CODEX -> scheme.secondaryContainer to scheme.onSecondaryContainer
        AgentKind.OPENCODE -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    LetterAvatar(kind.letters, container, content, modifier, size)
}

fun AgentState.color(): Color = when (this) {
    AgentState.NEEDS_YOU -> StatusColors.attention
    AgentState.WORKING -> StatusColors.busy
    AgentState.DONE -> StatusColors.ok
    AgentState.IDLE -> StatusColors.idle
}

/** Dot for most states, a small spinner while the agent works. */
@Composable
fun AgentStateIndicator(state: AgentState, modifier: Modifier = Modifier) {
    if (state == AgentState.WORKING) {
        CircularProgressIndicator(modifier.size(12.dp), color = state.color(), strokeWidth = 2.dp)
    } else {
        StatusDot(state.color(), modifier)
    }
}

/**
 * An inbox row: agent, title, what it is doing, where it runs. A pending approval shows the
 * command with Deny and Allow, a question an Answer button.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AgentRow(
    agent: Agent,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onMenu)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("agent-${agent.id}"),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            AgentAvatar(agent.kind)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        agent.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (agent.chief) Icon(Icons.Filled.EmojiEvents, "Chief", Modifier.size(16.dp), tint = StatusColors.attention)
                    if (agent.muted) Icon(Icons.Filled.NotificationsOff, "Muted", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    agent.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 2.dp)) {
                    Chip("${agent.host} · ${agent.project}", icon = Icons.Filled.Folder)
                    Chip(agent.model, icon = Icons.Filled.Memory)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(ago(agent.minutesAgo), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(10.dp))
                AgentStateIndicator(agent.state)
            }
        }
        when (val ask = agent.ask) {
            is Ask.Approval -> ApprovalStrip(ask, onApprove, onDeny, Modifier.padding(start = 40.dp, top = 8.dp))
            is Ask.Question -> OutlinedButton(onClick = onOpen, modifier = Modifier.padding(start = 40.dp, top = 6.dp)) { Text("Answer…") }
            null -> Unit
        }
    }
}

/** The command an agent wants to run, with Deny (✕) and Allow (✓). */
@Composable
fun ApprovalStrip(ask: Ask.Approval, onApprove: () -> Unit, onDeny: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.medium, modifier = Modifier.weight(1f)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(ask.action, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(ask.command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        FilledTonalIconButton(onClick = onDeny) { Icon(Icons.Filled.Close, contentDescription = "Deny") }
        FilledIconButton(
            onClick = onApprove,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = StatusColors.ok, contentColor = Color.Black),
        ) { Icon(Icons.Filled.Check, contentDescription = "Allow") }
    }
}

enum class InboxGrouping(val label: String) { STATUS("Status"), HOST("Host"), PROJECT("Project") }

/** Inbox sections for a lazy list: by status (Needs you, Working, Done, Idle, Archived) or by host or project. */
fun LazyListScope.inboxItems(
    agents: List<Agent>,
    grouping: InboxGrouping,
    showArchived: Boolean,
    idleExpanded: Boolean,
    onToggleIdle: () -> Unit,
    onOpen: (Agent) -> Unit,
    onMenu: (Agent) -> Unit,
    onApprove: (Agent) -> Unit,
    onDeny: (Agent) -> Unit,
) {
    val active = agents.filterNot { it.archived }
    fun rows(list: List<Agent>, keyPrefix: String) {
        items(list, key = { "$keyPrefix-${it.id}" }) { agent ->
            AgentRow(agent, { onOpen(agent) }, { onMenu(agent) }, { onApprove(agent) }, { onDeny(agent) })
        }
    }
    when (grouping) {
        InboxGrouping.STATUS -> for (state in AgentState.entries) {
            val list = active.filter { it.state == state }
            if (list.isEmpty()) continue
            val collapsible = state == AgentState.IDLE
            item(key = "header-$state") {
                SectionHeader(state.label, Modifier.then(if (collapsible) Modifier.clickable(onClick = onToggleIdle) else Modifier)) {
                    if (state == AgentState.NEEDS_YOU) {
                        Text("${list.size} need you", style = MaterialTheme.typography.labelMedium, color = StatusColors.attention)
                    } else {
                        Text(list.size.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (collapsible) {
                        Icon(if (idleExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (!collapsible || idleExpanded) rows(list, state.name)
        }
        InboxGrouping.HOST, InboxGrouping.PROJECT -> {
            val groups = active.groupBy { if (grouping == InboxGrouping.HOST) it.host else it.project }
            for ((name, list) in groups) {
                item(key = "header-$name") { SectionHeader(name) }
                rows(list.sortedBy { it.state.ordinal }, name)
            }
        }
    }
    val archived = agents.filter { it.archived }
    if (showArchived && archived.isNotEmpty()) {
        item(key = "header-archived") { SectionHeader("Archived") }
        rows(archived, "archived")
    }
}

/** Floating pill with the two busiest accounts; tap opens the usage sheet. */
@Composable
fun UsagePill(accounts: List<UsageAccount>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
        modifier = modifier.testTag("usage-pill"),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (account in accounts.take(2)) {
                val window = account.windows.first()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AgentAvatar(account.kind, size = 20.dp)
                    Text(account.kind.label.substringBefore(' '), style = MaterialTheme.typography.labelLarge)
                    Box(Modifier.width(56.dp)) {
                        LinearProgressIndicator(progress = { window.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
