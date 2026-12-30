package dev.motty.ui.terminal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.ago
import dev.motty.ui.agents.AgentAvatar
import dev.motty.ui.agents.AgentStateIndicator
import dev.motty.ui.common.LetterAvatar
import dev.motty.ui.common.PreviewTag
import dev.motty.ui.common.SectionHeader
import dev.motty.ui.common.StatusDot
import dev.motty.ui.common.previewToast
import dev.motty.ui.theme.StatusColors

/** What the live session is, for the top of the sidebar. */
data class LiveTarget(val host: String, val tmuxSession: String?, val connected: Boolean)

/**
 * The session sidebar over the terminal: search, Workspaces or Agents view, a host rail and
 * the live session. Tapping a row would jump to that pane; long-press opens the agent menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SessionSidebar(live: LiveTarget, onAgentMenu: (Agent) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val source = Features.agents
    var query by rememberSaveable { mutableStateOf("") }
    var agentsView by rememberSaveable { mutableStateOf(false) }
    var host by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(onBack = onClose)
    val hosts = source.workspaces.map { it.host }.distinct()
    fun jump(what: String) {
        previewToast(context, "jump to $what")
        onClose()
    }
    Box(Modifier.fillMaxSize().testTag("sidebar")) {
        // Scrim: a tap beside the panel closes it.
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxHeight().fillMaxWidth(0.86f).widthIn(max = 420.dp),
        ) {
            Row(Modifier.safeDrawingPadding()) {
                if (hosts.size >= 2) {
                    Column(
                        Modifier.fillMaxHeight().padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        for (name in hosts) {
                            Box(Modifier.clickable { host = if (host == name) null else name }) {
                                LetterAvatar(
                                    name.take(2).uppercase(),
                                    if (host == name) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                                    if (host == name) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    size = 40.dp,
                                )
                                StatusDot(StatusColors.ok, Modifier.align(Alignment.BottomEnd))
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Search workspaces, tabs, panes") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        IconToggleButton(checked = !agentsView, onCheckedChange = { agentsView = false }) {
                            Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = "Workspaces")
                        }
                        IconToggleButton(checked = agentsView, onCheckedChange = { agentsView = true }) {
                            Icon(Icons.Filled.SmartToy, contentDescription = "Agents")
                        }
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            SectionHeader("This session")
                            Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Terminal, contentDescription = null)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(live.host, style = MaterialTheme.typography.bodyLarge)
                                    Text(live.tmuxSession?.let { "tmux · $it" } ?: "plain shell", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                }
                                StatusDot(if (live.connected) StatusColors.ok else StatusColors.attention)
                            }
                        }
                        item {
                            SectionHeader(if (agentsView) "Agents" else "Workspaces") {
                                PreviewTag()
                                if (!agentsView) {
                                    IconButton(onClick = { previewToast(context, "create a workspace from a folder") }) {
                                        Icon(Icons.Filled.Add, contentDescription = "New workspace")
                                    }
                                }
                            }
                        }
                        val matches: (Agent) -> Boolean = { query.isBlank() || it.title.contains(query, ignoreCase = true) || it.project.contains(query, ignoreCase = true) }
                        if (agentsView) {
                            for (state in listOf(AgentState.NEEDS_YOU, AgentState.DONE, AgentState.WORKING, AgentState.IDLE)) {
                                val list = source.agents.filter { !it.archived && it.state == state && (host == null || it.host == host) && matches(it) }
                                if (list.isEmpty()) continue
                                item(key = "state-$state") { SectionHeader(state.label) }
                                items(list, key = { "agent-${it.id}" }) { agent ->
                                    SidebarAgentRow(agent, onClick = { jump(agent.title) }, onLongClick = { onAgentMenu(agent) })
                                }
                            }
                        } else {
                            for (space in source.workspaces.filter { host == null || it.host == host }) {
                                val agents = source.agentsIn(space).filter(matches)
                                val visible = query.isBlank() || space.name.contains(query, ignoreCase = true) || agents.isNotEmpty()
                                if (!visible) continue
                                item(key = "space-${space.key}") {
                                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(space.name, style = MaterialTheme.typography.titleSmall)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            space.branch + if (space.unpushed > 0) " ↑${space.unpushed}" else "",
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                items(agents, key = { "space-${space.key}-${it.id}" }) { agent ->
                                    SidebarAgentRow(agent, onClick = { jump(agent.title) }, onLongClick = { onAgentMenu(agent) })
                                }
                                items(space.shells, key = { "shell-${space.key}-$it" }) { shell ->
                                    Row(
                                        Modifier.fillMaxWidth().combinedClickable(onClick = { jump(shell) }, onLongClick = {}).padding(start = 44.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.width(10.dp))
                                        Text(shell)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarAgentRow(agent: Agent, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AgentStateIndicator(agent.state)
        Spacer(Modifier.width(10.dp))
        AgentAvatar(agent.kind, size = 24.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(agent.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text("${agent.model}  ${agent.context}%", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(ago(agent.minutesAgo), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
