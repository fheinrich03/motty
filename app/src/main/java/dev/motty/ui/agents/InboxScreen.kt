package dev.motty.ui.agents

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.nav.Route
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.PillChip
import dev.motty.ui.design.TextAction

/**
 * The inbox opened from the Terminal-focused Home: search, filters, grouping, every agent's
 * state and inline approvals.
 */
@Composable
fun InboxScreen(onOpen: (Agent) -> Unit, onUsage: () -> Unit, onBack: () -> Unit) {
    val source = Features.agents
    var query by rememberSaveable { mutableStateOf("") }
    var grouping by rememberSaveable { mutableStateOf(InboxGrouping.STATUS) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var idleExpanded by rememberSaveable { mutableStateOf(false) }
    var hostFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var replyTo by remember { mutableStateOf<Agent?>(null) }
    val hosts = source.agents.map { it.host }.distinct()
    val visible = source.agents.filter { agent ->
        (hostFilter == null || agent.host == hostFilter) &&
            (query.isBlank() || listOf(agent.title, agent.host, agent.project, agent.detail).any { it.contains(query, ignoreCase = true) })
    }
    PageScaffold(Route.Inbox.title, onBack = onBack, preview = true) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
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
                        PillChip("Archived", selected = showArchived, onClick = { showArchived = !showArchived })
                        if (hostFilter != null || query.isNotEmpty() || showArchived) {
                            TextAction("Clear", {
                                hostFilter = null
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
                )
            }
            UsageRing(
                Features.usage.accounts,
                onClick = onUsage,
                modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(20.dp),
            )
        }
    }
    replyTo?.let { agent -> ReplyDialog(agent, onDismiss = { replyTo = null }) }
}
