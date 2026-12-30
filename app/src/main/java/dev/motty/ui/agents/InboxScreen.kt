package dev.motty.ui.agents

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.nav.Route
import dev.motty.ui.common.MottyScaffold

/**
 * The inbox opened from the Terminal-focused Home: search, filters, grouping, every agent's
 * state and inline approvals.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(onOpen: (Agent) -> Unit, onMenu: (Agent) -> Unit, onUsage: () -> Unit, onBack: () -> Unit) {
    val source = Features.agents
    var query by rememberSaveable { mutableStateOf("") }
    var grouping by rememberSaveable { mutableStateOf(InboxGrouping.STATUS) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var idleExpanded by rememberSaveable { mutableStateOf(false) }
    var hostFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val hosts = source.agents.map { it.host }.distinct()
    val visible = source.agents.filter { agent ->
        (hostFilter == null || agent.host == hostFilter) &&
            (query.isBlank() || listOf(agent.title, agent.host, agent.project, agent.detail).any { it.contains(query, ignoreCase = true) })
    }
    MottyScaffold(Route.Inbox, onBack = onBack) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search agents, hosts, projects") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (option in InboxGrouping.entries) {
                            FilterChip(selected = grouping == option, onClick = { grouping = option }, label = { Text("By ${option.label.lowercase()}") })
                        }
                        for (host in hosts) {
                            FilterChip(selected = hostFilter == host, onClick = { hostFilter = if (hostFilter == host) null else host }, label = { Text(host) })
                        }
                        FilterChip(selected = showArchived, onClick = { showArchived = !showArchived }, label = { Text("Archived") })
                        if (hostFilter != null || query.isNotEmpty() || showArchived) {
                            TextButton(onClick = {
                                hostFilter = null
                                query = ""
                                showArchived = false
                            }) { Text("Clear") }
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
                    onMenu = onMenu,
                    onApprove = { source.approve(it.id) },
                    onDeny = { source.deny(it.id) },
                )
            }
            UsagePill(Features.usage.accounts, onClick = onUsage, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }
}
