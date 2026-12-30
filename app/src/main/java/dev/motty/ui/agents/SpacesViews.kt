package dev.motty.ui.agents

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Workspace
import dev.motty.features.agents.ago
import dev.motty.ui.common.StatusDot
import dev.motty.ui.theme.StatusColors

/** Host chips over the spaces list: All plus one per host. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostFilterChips(hosts: List<String>, selected: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("All") })
        for (host in hosts) {
            FilterChip(
                selected = selected == host,
                onClick = { onSelect(host) },
                label = { Text(host) },
                leadingIcon = { Icon(Icons.Filled.Dns, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
        }
    }
}

/**
 * Spaces: per host, its tmux or herdr workspaces with branch, shells and a dot per agent state.
 * Tapping a workspace shows its agents.
 */
fun LazyListScope.spacesItems(
    workspaces: List<Workspace>,
    agentsIn: (Workspace) -> List<Agent>,
    expanded: Set<String>,
    onToggle: (Workspace) -> Unit,
    onOpenAgent: (Agent) -> Unit,
    onMenu: (Agent) -> Unit,
    onShell: (Workspace, String) -> Unit,
    onNewWorkspace: (String) -> Unit,
) {
    for ((host, list) in workspaces.groupBy { it.host }) {
        item(key = "space-host-$host") {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Dns, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(host, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.width(8.dp))
                Text(list.first().multiplexer, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { onNewWorkspace(host) }) { Icon(Icons.Filled.Add, contentDescription = "New workspace on $host") }
            }
        }
        for (space in list) {
            item(key = "space-${space.host}-${space.name}") {
                WorkspaceCard(space, agentsIn(space), space.key in expanded, { onToggle(space) }, onOpenAgent, onMenu) { onShell(space, it) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkspaceCard(
    space: Workspace,
    agents: List<Agent>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenAgent: (Agent) -> Unit,
    onMenu: (Agent) -> Unit,
    onShell: (String) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                agents.firstOrNull()?.let { AgentAvatar(it.kind, size = 32.dp) }
                    ?: Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(space.name, style = MaterialTheme.typography.titleMedium)
                    val dirty = if (space.dirty) " *" else ""
                    val unpushed = if (space.unpushed > 0) " ↑${space.unpushed}" else ""
                    val shells = when (space.shells.size) {
                        0 -> ""
                        1 -> " · 1 shell"
                        else -> " · ${space.shells.size} shells"
                    }
                    Text(
                        "${space.branch}$dirty$unpushed$shells",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (state in AgentState.entries) {
                        val count = agents.count { it.state == state }
                        if (count == 0) continue
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            AgentStateIndicator(state)
                            Text(count.toString(), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            if (expanded) {
                for (agent in agents) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .combinedClickable(onClick = { onOpenAgent(agent) }, onLongClick = { onMenu(agent) })
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AgentAvatar(agent.kind, size = 22.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(agent.title, style = MaterialTheme.typography.bodyLarge)
                            val status = if (agent.state == AgentState.NEEDS_YOU) "wants you" else "${agent.model} · ${100 - agent.context}% left"
                            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(ago(agent.minutesAgo), style = MaterialTheme.typography.labelSmall)
                            AgentStateIndicator(agent.state, Modifier.padding(top = 4.dp))
                        }
                    }
                }
                for (shell in space.shells) {
                    Row(
                        Modifier.fillMaxWidth().clickable { onShell(shell) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Text(shell, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

/** A coloured dot with a count, as used in compact headers. */
@Composable
fun CountDot(count: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        StatusDot(StatusColors.ok)
        Text(count.toString(), style = MaterialTheme.typography.labelMedium)
    }
}
