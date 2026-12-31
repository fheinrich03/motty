package dev.motty.ui.agents

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.KeyboardAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Timelapse
import dev.motty.ui.design.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Workspace
import dev.motty.features.agents.ago
import dev.motty.session.SessionTarget
import dev.motty.ui.design.InlineRow
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PillChip
import dev.motty.ui.design.PopoverBack
import dev.motty.ui.design.PopoverCaption
import dev.motty.ui.design.PopoverDivider
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.RoundIconButton
import dev.motty.ui.design.StatusDot
import dev.motty.ui.design.TextAction
import dev.motty.ui.design.previewToast

/** A host in the Spaces list: a saved host ([real]) or one only a test's sample inbox knows. */
data class SpacesHost(val name: String, val multiplexers: List<String>, val real: Boolean)

/** The open terminal, shown as a space on its host. */
data class LiveSpace(val host: String, val name: String, val transport: String, val connected: Boolean)

/** Which spaces and agents the filter row lets through. */
data class SpacesFilter(
    val host: String? = null,
    val kind: AgentKind? = null,
    val showInactive: Boolean = true,
    val query: String = "",
)

/** What a tap or menu item in the Spaces list does. */
class SpacesActions(
    val openAgent: (Agent) -> Unit,
    val reply: (Agent) -> Unit,
    val newWorkspace: (host: String, multiplexer: String) -> Unit,
    val openLive: () -> Unit,
    /** Attaches the space's tmux or herdr session in the terminal. */
    val openSpace: (Workspace) -> Unit,
    /** Focuses a workspace, tab or pane of the space's herdr session and shows it in the terminal. */
    val openHerdr: (Workspace, SessionTarget.Herdr) -> Unit,
    val closeLive: () -> Unit,
    val toolbarSettings: () -> Unit,
    val newAgent: (Workspace) -> Unit,
)

/**
 * The row above the spaces: motty-host status (opens Hosts), a chip per host, search and filter.
 */
@Composable
fun SpacesFilterBar(
    hosts: List<SpacesHost>,
    hookedHosts: Int,
    filter: SpacesFilter,
    onFilter: (SpacesFilter) -> Unit,
    onHook: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(FilterMenu.CLOSED) }
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InlineRow(
            Modifier.clip(MottyShapes.pill).clickable(onClick = onHook).padding(horizontal = 4.dp, vertical = 8.dp).testTag("spaces-hook"),
            gap = 5.dp,
        ) {
            Icon(Icons.Outlined.Hub, contentDescription = "motty-host", tint = MottyColors.textSecondary, modifier = Modifier.size(18.dp))
            StatusDot(if (hookedHosts > 0) MottyColors.textSecondary else MottyColors.idle, size = 7.dp)
            Text(hookedHosts.toString(), style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
        }
        Spacer(Modifier.width(8.dp))
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            PillChip("All", selected = filter.host == null, onClick = { onFilter(filter.copy(host = null)) })
            for (host in hosts) {
                Spacer(Modifier.width(8.dp))
                PillChip(
                    host.name,
                    selected = filter.host == host.name,
                    onClick = { onFilter(filter.copy(host = if (filter.host == host.name) null else host.name)) },
                    icon = Icons.Outlined.Dns,
                    iconTint = MottyColors.host(host.name),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        RoundIconButton(Icons.Outlined.Search, "Search", onSearch)
        Spacer(Modifier.width(8.dp))
        Box {
            RoundIconButton(Icons.AutoMirrored.Outlined.Sort, "Filter", { menu = FilterMenu.ROOT })
            PopoverMenu(expanded = menu != FilterMenu.CLOSED, onDismissRequest = { menu = FilterMenu.CLOSED }) {
                when (menu) {
                    FilterMenu.ROOT, FilterMenu.CLOSED -> {
                        PopoverItem("Host: ${filter.host ?: "All"}", { menu = FilterMenu.HOST }, leading = Icons.Outlined.Dns, submenu = true)
                        PopoverItem("Agent: ${filter.kind?.label ?: "All agents"}", { menu = FilterMenu.AGENT }, leading = Icons.Outlined.SmartToy, submenu = true)
                        PopoverItem(
                            "Show inactive",
                            { onFilter(filter.copy(showInactive = !filter.showInactive)) },
                            icon = if (filter.showInactive) Icons.Filled.Check else null,
                            leading = Icons.Outlined.Timelapse,
                        )
                    }
                    FilterMenu.HOST -> {
                        PopoverBack("Host") { menu = FilterMenu.ROOT }
                        PopoverItem("All", { onFilter(filter.copy(host = null)); menu = FilterMenu.CLOSED }, if (filter.host == null) Icons.Filled.Check else null)
                        for (host in hosts) {
                            PopoverItem(host.name, { onFilter(filter.copy(host = host.name)); menu = FilterMenu.CLOSED }, if (filter.host == host.name) Icons.Filled.Check else null)
                        }
                    }
                    FilterMenu.AGENT -> {
                        PopoverBack("Agent") { menu = FilterMenu.ROOT }
                        PopoverItem("All agents", { onFilter(filter.copy(kind = null)); menu = FilterMenu.CLOSED }, if (filter.kind == null) Icons.Filled.Check else null)
                        for (kind in AgentKind.entries) {
                            PopoverItem(kind.label, { onFilter(filter.copy(kind = kind)); menu = FilterMenu.CLOSED }, if (filter.kind == kind) Icons.Filled.Check else null)
                        }
                    }
                }
            }
        }
    }
}

private enum class FilterMenu { CLOSED, ROOT, HOST, AGENT }

/**
 * Spaces: per host its header (multiplexers, + for a new workspace), the open terminal if it runs
 * there, the spaces with running agents as cards, and the rest folded into one "inactive" card.
 */
fun LazyListScope.spacesItems(
    hosts: List<SpacesHost>,
    workspaces: List<Workspace>,
    agentsIn: (Workspace) -> List<Agent>,
    live: LiveSpace?,
    filter: SpacesFilter,
    inactiveOpen: Set<String>,
    onToggleInactive: (String) -> Unit,
    actions: SpacesActions,
) {
    fun visibleAgents(space: Workspace) = agentsIn(space).filter { agent ->
        (filter.kind == null || agent.kind == filter.kind) &&
            (filter.query.isBlank() || listOf(agent.title, space.name, space.host).any { it.contains(filter.query, ignoreCase = true) })
    }
    for (host in hosts) {
        if (filter.host != null && filter.host != host.name) continue
        val spaces = workspaces.filter { it.host == host.name }
            .filter { space -> filter.query.isBlank() || space.name.contains(filter.query, ignoreCase = true) || visibleAgents(space).isNotEmpty() }
        // A herdr session always shows its tree.
        val (active, inactive) = spaces.partition { space -> space.herdr.isNotEmpty() || agentsIn(space).any { it.state != AgentState.IDLE } }
        val liveHere = live?.takeIf { it.host == host.name }
        item(key = "space-host-${host.name}") {
            SpacesHostHeader(host, onNew = { actions.newWorkspace(host.name, it) })
        }
        if (liveHere != null) {
            item(key = "space-live-${host.name}") { LiveSpaceCard(liveHere, actions) }
        }
        for (space in active) {
            item(key = "space-${space.key}") { SpaceCard(space, visibleAgents(space), actions) }
        }
        if (inactive.isNotEmpty() && filter.showInactive) {
            item(key = "space-inactive-${host.name}") {
                InactiveSpacesCard(inactive, agentsIn, open = host.name in inactiveOpen, onToggle = { onToggleInactive(host.name) }, onOpen = actions.openSpace)
            }
        }
        if (host.real && liveHere == null && spaces.isEmpty()) {
            item(key = "space-empty-${host.name}") {
                SpaceSurface(Modifier.testTag("space-connect-${host.name}")) {
                    Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("No terminal open", style = MottyType.rowTitle, color = MottyColors.textSecondary, modifier = Modifier.weight(1f))
                        TextAction("Connect", { actions.newWorkspace(host.name, host.multiplexers.first()) })
                    }
                }
            }
        }
    }
}

/** The dark rounded card every space sits on. */
@Composable
private fun SpaceSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(MottyShapes.card).background(MottyColors.card)) {
        content()
    }
}

/** Host name in bold with its server glyph and multiplexers; + opens the new-workspace menu. */
@Composable
private fun SpacesHostHeader(host: SpacesHost, onNew: (multiplexer: String) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var submenu by remember { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Dns, contentDescription = null, tint = MottyColors.host(host.name), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(host.name, style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text)
        Spacer(Modifier.width(8.dp))
        MetaText(host.multiplexers.joinToString(" · "), Modifier.weight(1f))
        Box {
            RoundIconButton(Icons.Outlined.Add, "New workspace on ${host.name}", { menu = true }, size = 28.dp, iconSize = 18.dp, modifier = Modifier.testTag("space-new-${host.name}"))
            PopoverMenu(expanded = menu, onDismissRequest = { menu = false; submenu = null }) {
                val open = submenu
                if (open == null) {
                    host.multiplexers.forEachIndexed { index, multiplexer ->
                        if (index > 0) PopoverDivider()
                        PopoverItem(multiplexer, { submenu = multiplexer }, submenu = true)
                    }
                } else {
                    PopoverBack(open) { submenu = null }
                    PopoverItem("New workspace…", {
                        menu = false
                        submenu = null
                        onNew(open)
                    }, leading = Icons.Outlined.Add)
                    PopoverGap()
                    PopoverItem("Recently closed", { menu = false; previewToast(context, "reopen a recently closed workspace") }, leading = Icons.Outlined.Folder, inactive = true)
                }
            }
        }
    }
}

/** The open terminal as a space: tap returns to it, long-press offers settings and Close. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveSpaceCard(live: LiveSpace, actions: SpacesActions) {
    var menu by remember { mutableStateOf(false) }
    Box {
        SpaceSurface(
            Modifier
                .combinedClickable(onClick = actions.openLive, onLongClick = { menu = true })
                .testTag("live-session"),
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(live.name, style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text, modifier = Modifier.weight(1f))
                    StatusDot(if (live.connected) MottyColors.ok else MottyColors.attention)
                }
                MetaText("${live.transport} · ${if (live.connected) "connected" else "reconnecting"} · 1 shell", Modifier.padding(top = 2.dp))
            }
        }
        PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
            PopoverItem("Open", { menu = false; actions.openLive() }, Icons.Outlined.Terminal)
            PopoverItem("Toolbar & shortcuts", { menu = false; actions.toolbarSettings() }, Icons.Outlined.KeyboardAlt)
            PopoverGap()
            PopoverItem("Close session", { menu = false; actions.closeLive() }, Icons.Filled.Close, destructive = true)
        }
    }
}

/** A space with running agents: name, branch and shells, then every agent as a row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpaceCard(space: Workspace, agents: List<Agent>, actions: SpacesActions) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Box {
        SpaceSurface {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = { actions.openSpace(space) }, onLongClick = { menu = true })
                        .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(space.name, style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text)
                        MetaText(spaceMeta(space), Modifier.padding(top = 2.dp))
                    }
                    InlineRow(gap = 4.dp) {
                        Icon(Icons.Outlined.SmartToy, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(16.dp))
                        val working = agents.count { it.state == AgentState.WORKING }
                        if (working > 0) AgentStateIndicator(AgentState.WORKING)
                        Text(agents.size.toString(), style = MottyType.rowSubtitle, color = MottyColors.text)
                    }
                }
                if (space.herdr.isNotEmpty()) {
                    HerdrSpaceTree(space, agents, actions)
                } else {
                    for (agent in agents) SpaceAgentRow(agent, actions)
                }
                Spacer(Modifier.size(6.dp))
            }
        }
        PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
            PopoverItem("Open in terminal", { menu = false; actions.openSpace(space) }, Icons.Outlined.Terminal)
            PopoverItem("Agent…", { menu = false; actions.newAgent(space) }, Icons.Outlined.AutoAwesome, inactive = true)
            PopoverItem("New tab", { menu = false; previewToast(context, "open a new tab in ${space.name}") }, Icons.Outlined.Add, inactive = true)
            PopoverItem("Rename…", { menu = false; previewToast(context, "rename ${space.name}") }, Icons.Outlined.Edit, inactive = true)
            PopoverGap()
            PopoverItem("Close workspace", { menu = false; previewToast(context, "close ${space.name}") }, Icons.Filled.Close, destructive = true, inactive = true)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpaceAgentRow(agent: Agent, actions: SpacesActions) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = { actions.openAgent(agent) }, onLongClick = { menu = true })
                .padding(horizontal = 18.dp, vertical = 9.dp)
                .testTag("space-agent-${agent.id}"),
            verticalAlignment = Alignment.Top,
        ) {
            AgentAvatar(agent.kind, Modifier.padding(top = 1.dp), size = 20.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(agent.title, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // motty-host reports no context usage, so real agents show only their model.
                val status = when {
                    agent.state == AgentState.NEEDS_YOU -> "wants you"
                    agent.live != null -> agent.model.ifEmpty { agent.kind.label }
                    else -> "${agent.model} · ${100 - agent.context} % left"
                }
                MetaText(status, color = if (agent.state == AgentState.NEEDS_YOU) MottyColors.attention else MottyColors.textSecondary)
            }
            Column(horizontalAlignment = Alignment.End) {
                MetaText(ago(agent.minutesAgo))
                AgentStateIndicator(agent.state, Modifier.padding(top = 6.dp))
            }
        }
        AgentPopover(agent, expanded = menu, onDismiss = { menu = false }, onReply = actions.reply)
    }
}

/**
 * A herdr session's workspaces in its card, each with its tabs as chips and its agents below.
 * herdr's focused workspace and every workspace's active tab are highlighted; a tap focuses it.
 */
@Composable
private fun HerdrSpaceTree(space: Workspace, agents: List<Agent>, actions: SpacesActions) {
    for (workspace in space.herdr) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .clip(MottyShapes.small)
                .background(if (workspace.focused) MottyColors.accentContainer else Color.Transparent)
                .clickable { actions.openHerdr(space, SessionTarget.Herdr(space.name, workspace = workspace.id)) }
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("space-herdr-workspace-${space.name}-${workspace.id}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.GridView, contentDescription = null, tint = if (workspace.focused) MottyColors.accent else MottyColors.textSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                workspace.label,
                style = MottyType.rowTitle.copy(fontWeight = if (workspace.focused) FontWeight.SemiBold else FontWeight.Normal),
                color = MottyColors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (workspace.focused) MetaText("focused", color = MottyColors.accent)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 34.dp, end = 18.dp, bottom = 4.dp)) {
            for (tab in workspace.tabs) {
                PillChip(
                    tab.label,
                    selected = tab.active,
                    onClick = { actions.openHerdr(space, SessionTarget.Herdr(space.name, tab = tab.id)) },
                    icon = Icons.Outlined.Tab,
                    modifier = Modifier.testTag("space-herdr-tab-${space.name}-${tab.id}"),
                )
                Spacer(Modifier.width(6.dp))
            }
        }
        for (agent in agents.filter { it.live?.herdr?.workspace == workspace.id }) SpaceAgentRow(agent, actions)
    }
}

/** Spaces without a running agent, folded into one card that opens into a list. */
@Composable
private fun InactiveSpacesCard(spaces: List<Workspace>, agentsIn: (Workspace) -> List<Agent>, open: Boolean, onToggle: () -> Unit, onOpen: (Workspace) -> Unit) {
    val idle = spaces.sumOf { space -> agentsIn(space).size }
    SpaceSurface {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${spaces.size} inactive space${if (spaces.size == 1) "" else "s"}",
                    style = MottyType.rowTitle,
                    color = MottyColors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (idle > 0) MetaText("$idle idle")
                Spacer(Modifier.width(6.dp))
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null, tint = MottyColors.textSecondary)
            }
            if (open) {
                for (space in spaces) {
                    val agents = agentsIn(space)
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(space) }.padding(horizontal = 18.dp, vertical = 11.dp).testTag("space-open-${space.key}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            space.name,
                            style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                            color = MottyColors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        MetaText(listOf(space.branch.ifEmpty { space.multiplexer } + if (space.dirty) " *" else "", if (agents.isEmpty()) "no agents" else "${agents.size} idle").joinToString(" · "))
                    }
                }
            }
        }
    }
}

private fun spaceMeta(space: Workspace): String {
    val dirty = if (space.dirty) " *" else ""
    val unpushed = if (space.unpushed > 0) " ↑${space.unpushed}" else ""
    val shells = when (space.shells.size) {
        0 -> ""
        1 -> " · 1 shell"
        else -> " · ${space.shells.size} shells"
    }
    return "${space.branch.ifEmpty { space.multiplexer }}$dirty$unpushed$shells"
}
