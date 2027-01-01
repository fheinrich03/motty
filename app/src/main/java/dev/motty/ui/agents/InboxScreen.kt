package dev.motty.ui.agents

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.motty.agents.LiveAgentSource
import dev.motty.features.Features
import dev.motty.features.agents.AgentSource
import dev.motty.features.agents.Agent
import dev.motty.features.agents.isSubagent
import dev.motty.nav.Route
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.Refreshable
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.PillChip
import dev.motty.ui.design.TextAction

/**
 * The full inbox page: search, filters, grouping, every agent's
 * state and inline approvals. Pull down to ask the hosts again.
 */
@Composable
fun InboxScreen(onOpen: (Agent) -> Unit, onBack: () -> Unit, onTerminal: (Agent) -> Unit = {}) {
    val context = LocalContext.current
    val source = Features.inbox(context)
    val live = source as? LiveAgentSource
    var query by rememberSaveable { mutableStateOf("") }
    var grouping by rememberSaveable { mutableStateOf(InboxGrouping.STATUS) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var idleExpanded by rememberSaveable { mutableStateOf(false) }
    var hostFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var agentFilter by rememberSaveable(stateSaver = InboxFilter.Saver) { mutableStateOf(InboxFilter()) }
    var replyTo by remember { mutableStateOf<Agent?>(null) }
    val hosts = source.agents.map { it.host }.distinct()
    val visible = source.agents.filter { agent ->
        (hostFilter == null || agent.host == hostFilter) &&
            agentFilter.allows(agent, source.isSubagent(agent)) &&
            (query.isBlank() || listOf(agent.title, agent.host, agent.project, agent.detail).any { it.contains(query, ignoreCase = true) })
    }
    PageScaffold(Route.Inbox.title, onBack = onBack) { padding ->
        Refreshable(
            refreshing = live?.refreshing == true,
            onRefresh = { live?.pullToRefresh() },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(Modifier.fillMaxSize().testTag("inbox-list"), contentPadding = PaddingValues(bottom = 96.dp)) {
                item {
                    FilledField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "Search agents, hosts, projects",
                        leading = Icons.Outlined.Search,
                        shape = MottyShapes.pill,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (option in InboxGrouping.entries) {
                            PillChip("By ${option.label.lowercase()}", selected = grouping == option, onClick = { grouping = option })
                        }
                        for (host in hosts) {
                            PillChip(
                                host,
                                selected = hostFilter == host,
                                onClick = { hostFilter = if (hostFilter == host) null else host },
                                icon = Icons.Outlined.Dns,
                                iconTint = MottyColors.host(host),
                            )
                        }
                        InboxFilterChips(agentFilter, { agentFilter = it })
                        PillChip("Archived", selected = showArchived, onClick = { showArchived = !showArchived })
                        if (hostFilter != null || query.isNotEmpty() || showArchived || agentFilter.active) {
                            TextAction("Clear", {
                                hostFilter = null
                                agentFilter = InboxFilter()
                                query = ""
                                showArchived = false
                            })
                        }
                    }
                }
                inboxItems(
                    agents = visible,
                    grouping = grouping,
                    showArchived = showArchived,
                    idleExpanded = idleExpanded,
                    onToggleIdle = { idleExpanded = !idleExpanded },
                    onOpen = onOpen,
                    onApprove = { source.approve(it.id) },
                    onDeny = { source.deny(it.id) },
                    onReply = { replyTo = it },
                    onTerminal = onTerminal,
                    subagent = { source.isSubagent(it) },
                )
                inboxNotes(source)
            }
        }
    }
    replyTo?.let { agent -> ReplyDialog(agent, onDismiss = { replyTo = null }) }
}

/**
 * Under the inbox: why a host shows no agents (password login, no motty-host, unreachable), or
 * how agents get here when there are none at all.
 */
fun LazyListScope.inboxNotes(source: AgentSource) {
    val live = source as? LiveAgentSource ?: return
    val problems = live.problems
    if (problems.isNotEmpty()) {
        item(key = "inbox-problems") {
            SectionLabel("Hosts")
            for (host in problems) {
                Footnote("${host.label}: ${host.problem}", Modifier.padding(horizontal = 20.dp, vertical = 4.dp).testTag("inbox-problem-${host.hostId}"))
            }
        }
    }
    if (live.agents.isEmpty()) {
        item(key = "inbox-empty") {
            Footnote(
                "No agents yet. Claude Code, Codex and OpenCode in tmux show up here once motty-host is installed on the host " +
                    "and the host uses a key login. Pull down to check again.",
                Modifier.padding(horizontal = 20.dp, vertical = 16.dp).testTag("inbox-empty"),
            )
        }
    }
}
