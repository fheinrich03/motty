package dev.motty.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import dev.motty.MottyViewModel
import dev.motty.data.HomeStyle
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.features.agents.chief
import dev.motty.features.agents.needsYouCount
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.session.LinkState
import dev.motty.ui.agents.HostFilterChips
import dev.motty.ui.agents.InboxGrouping
import dev.motty.ui.agents.UsagePill
import dev.motty.ui.agents.inboxItems
import dev.motty.ui.agents.spacesItems
import dev.motty.ui.common.PreviewTag
import dev.motty.ui.common.SectionHeader
import dev.motty.ui.common.SettingsGroup
import dev.motty.ui.common.StatusDot
import dev.motty.ui.common.previewToast
import dev.motty.ui.settings.HostRow
import dev.motty.ui.settings.Page
import dev.motty.ui.settings.PreviewSettings
import dev.motty.ui.theme.StatusColors

/** Home in the style chosen under Settings › Home. */
@Composable
fun HomeScreen(model: MottyViewModel) {
    when (model.homeStyle) {
        HomeStyle.TERMINAL -> TerminalHome(model)
        HomeStyle.AGENT -> AgentHome(model)
    }
}

/** Opens an agent: details, or Chat View when "Show as Chat" is on. */
fun openAgent(model: MottyViewModel, agent: Agent) {
    val asChat = PreviewSettings.values["chat.showAsChat"] as? Boolean ?: false
    model.nav.push(if (asChat) Route.Chat(agent.id) else Route.AgentDetail(agent.id))
}

@Composable
private fun HeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, badge: Int = 0, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.testTag("home-$label")) {
        if (badge > 0) {
            BadgedBox(badge = { Badge { Text(badge.toString()) } }) { Icon(icon, contentDescription = label) }
        } else {
            Icon(icon, contentDescription = label)
        }
    }
}

/** Terminal-focused Home: the open session as a card, then every saved host. */
@Composable
private fun TerminalHome(model: MottyViewModel) {
    val agents = Features.agents
    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { model.nav.sheet = Sheet.NewHost }, modifier = Modifier.testTag("home-add")) {
                Icon(Icons.Filled.Add, contentDescription = "Add host")
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("motty", style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                    HeaderIcon(Icons.Filled.Inbox, "Inbox", badge = agents.needsYouCount) { model.nav.push(Route.Inbox) }
                    HeaderIcon(Icons.Filled.Language, "Web servers") { model.nav.sheet = Sheet.WebServers }
                    HeaderIcon(Icons.Filled.QueryStats, "Usage") { model.nav.sheet = Sheet.Usage }
                    HeaderIcon(Icons.Filled.Settings, "Settings") { model.nav.push(Route.Settings) }
                }
            }
            if (model.session != null) {
                item { SectionHeader("Sessions") }
                item { LiveSessionCard(model) }
            }
            item {
                SectionHeader("Connections") {
                    Surface(
                        onClick = { model.nav.push(Route.SettingsPage(Page.SETUP_GUIDE)) },
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusDot(StatusColors.ok)
                            Text("motty-host", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(model.hosts.size.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (model.hosts.isEmpty()) {
                item {
                    SettingsGroup {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("No hosts yet", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Add your dev machine to connect over SSH or Mosh. Its tmux sessions show up when you connect.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = { model.nav.sheet = Sheet.NewHost }) { Text("Add host") }
                        }
                    }
                }
            }
            items(model.hosts, key = { it.id }) { host ->
                SettingsGroup(Modifier.padding(vertical = 4.dp)) {
                    HostRow(host, model.hostActions, onClick = { model.connect(host) }, modifier = Modifier.testTag("host-${host.label}"))
                }
            }
        }
    }
}

/** The live terminal, minimized: tap to return, long-press to close. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveSessionCard(model: MottyViewModel) {
    val host = model.sessionHost ?: return
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 16.dp)) {
        Column(
            Modifier
                .width(200.dp)
                .combinedClickable(onClick = { model.nav.bringToFront(Route.Terminal) }, onLongClick = { menu = true })
                .testTag("live-session"),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(StatusColors.terminal, MaterialTheme.shapes.large)
                    .padding(10.dp),
            ) {
                Column {
                    Text(
                        "${host.username}@${host.hostname}",
                        color = Color(0xFFB0B8C0),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text("$ ▍", color = Color.White, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    Text(
                        if (host.useMosh) "Mosh" else "SSH",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(host.label, style = MaterialTheme.typography.titleSmall)
                StatusDot(if (model.linkState == LinkState.CONNECTED) StatusColors.ok else StatusColors.attention)
            }
            Text(
                model.tmuxSession?.let { ">_ $it" } ?: ">_ shell",
                color = MaterialTheme.colorScheme.primary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; model.nav.bringToFront(Route.Terminal) })
            DropdownMenuItem(text = { Text("Close") }, onClick = { menu = false; model.disconnect() })
        }
    }
}

/** Agent-focused Home: Inbox or Spaces of every host, usage pill and the Chief button. */
@Composable
private fun AgentHome(model: MottyViewModel) {
    val context = LocalContext.current
    val agents = Features.agents
    var spaces by rememberSaveable { mutableStateOf(false) }
    var idleExpanded by rememberSaveable { mutableStateOf(false) }
    var hostFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { if (agents.chief != null) model.nav.push(Route.Chief) else model.nav.sheet = Sheet.ChiefSetup },
                modifier = Modifier.testTag("home-chief"),
            ) { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "Chief") }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row {
                                IconToggleButton(checked = !spaces, onCheckedChange = { spaces = false }, modifier = Modifier.testTag("home-Inbox")) {
                                    BadgedBox(badge = { if (agents.needsYouCount > 0) Badge { Text(agents.needsYouCount.toString()) } }) {
                                        Icon(Icons.Filled.Inbox, contentDescription = "Inbox")
                                    }
                                }
                                IconToggleButton(checked = spaces, onCheckedChange = { spaces = true }, modifier = Modifier.testTag("home-Spaces")) {
                                    Icon(Icons.Filled.GridView, contentDescription = "Spaces")
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        PreviewTag()
                        Spacer(Modifier.weight(1f))
                        HeaderIcon(Icons.Filled.Terminal, "Terminals") { model.nav.sheet = Sheet.Connect }
                        HeaderIcon(Icons.Filled.Language, "Web servers") { model.nav.sheet = Sheet.WebServers }
                        HeaderIcon(Icons.Filled.Settings, "Settings") { model.nav.push(Route.Settings) }
                    }
                }
                if (model.session != null) item { LiveSessionBar(model) }
                if (!spaces) {
                    inboxItems(
                        agents = agents.agents,
                        grouping = InboxGrouping.STATUS,
                        showArchived = false,
                        idleExpanded = idleExpanded,
                        onToggleIdle = { idleExpanded = !idleExpanded },
                        onOpen = { openAgent(model, it) },
                        onMenu = { model.nav.sheet = Sheet.AgentMenu(it.id) },
                        onApprove = { agents.approve(it.id) },
                        onDeny = { agents.deny(it.id) },
                    )
                } else {
                    item {
                        HostFilterChips(
                            agents.workspaces.map { it.host }.distinct(),
                            hostFilter,
                            { hostFilter = it },
                            Modifier.padding(top = 8.dp),
                        )
                    }
                    spacesItems(
                        workspaces = agents.workspaces.filter { hostFilter == null || it.host == hostFilter },
                        agentsIn = agents::agentsIn,
                        expanded = expanded,
                        onToggle = { space -> expanded = if (space.key in expanded) expanded - space.key else expanded + space.key },
                        onOpenAgent = { openAgent(model, it) },
                        onMenu = { model.nav.sheet = Sheet.AgentMenu(it.id) },
                        onShell = { space, shell -> previewToast(context, "open \"$shell\" of ${space.name} in the terminal") },
                        onNewWorkspace = { host -> previewToast(context, "start a new workspace on $host from a folder") },
                    )
                }
            }
            UsagePill(
                Features.usage.accounts,
                onClick = { model.nav.sheet = Sheet.Usage },
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
            )
        }
    }
}

/** A minimized terminal on the Agent-focused Home. */
@Composable
private fun LiveSessionBar(model: MottyViewModel) {
    val host = model.sessionHost ?: return
    Surface(
        onClick = { model.nav.bringToFront(Route.Terminal) },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("live-session"),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.Terminal, contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(host.label, style = MaterialTheme.typography.titleSmall)
                Text(model.tmuxSession ?: "shell", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
            StatusDot(if (model.linkState == LinkState.CONNECTED) StatusColors.ok else StatusColors.attention)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}
