package dev.motty.ui.agents

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.KeyboardAlt
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Timelapse
import androidx.compose.material.icons.outlined.ViewColumn
import dev.motty.ui.design.Icon
import dev.motty.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.HerdrSpace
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
import dev.motty.ui.design.PopoverDivider
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.RoundIconButton
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.StatusDot
import dev.motty.ui.design.TextAction
import dev.motty.ui.design.fadingRightEdge
import dev.motty.ui.design.previewToast

/** A host in the Spaces list: a saved host ([real]) or one only a test's sample inbox knows. */
data class SpacesHost(val name: String, val multiplexers: List<String>, val real: Boolean)

/**
 * The hosts Spaces and the jump dialog list: the saved ones by label (two with the same label share
 * one entry), then those only a test's stand-in inbox reports. herdr is listed where a session runs it.
 */
fun spacesHosts(savedLabels: List<String>, workspaces: List<Workspace>): List<SpacesHost> {
    val saved = savedLabels.distinct().map { label ->
        val herdr = workspaces.any { it.host == label && it.multiplexer == "herdr" }
        SpacesHost(label, if (herdr) listOf("tmux", "herdr") else listOf("tmux"), real = true)
    }
    val others = workspaces.groupBy { it.host }
        .filterKeys { name -> saved.none { it.name == name } }
        .map { (name, list) -> SpacesHost(name, list.map { it.multiplexer }.distinct(), real = false) }
    return saved + others
}

/**
 * The open terminal on [host]: [name] is its tmux or herdr session ([multiplexer]), or "shell"
 * for a plain shell ([multiplexer] null).
 */
data class LiveSpace(val host: String, val name: String, val transport: String, val connected: Boolean, val multiplexer: String? = null) {
    /** Whether [space] is the session this terminal shows. */
    fun shows(space: Workspace) = space.host == host && space.name == name && space.multiplexer == multiplexer
}

/** Which spaces and agents the filter row lets through. */
data class SpacesFilter(
    val host: String? = null,
    val kind: AgentKind? = null,
    val showInactive: Boolean = true,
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
    /** The three-dot menus of sessions, workspaces, tabs and panes. */
    val menu: SpaceMenuActions,
)

/**
 * The filter for the spaces, the left part of Home's top row: the filter button, then a chip per
 * host in a row that scrolls sideways and fades out at its right edge, where the fixed header
 * buttons follow. Tapping the chosen host's chip again shows all hosts.
 */
@Composable
fun SpacesFilterBar(
    hosts: List<SpacesHost>,
    filter: SpacesFilter,
    onFilter: (SpacesFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(FilterMenu.CLOSED) }
    Row(modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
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
        Row(Modifier.weight(1f).fadingRightEdge().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 24.dp)) {
            for ((index, host) in hosts.withIndex()) {
                if (index > 0) Spacer(Modifier.width(8.dp))
                PillChip(
                    host.name,
                    selected = filter.host == host.name,
                    onClick = { onFilter(filter.copy(host = if (filter.host == host.name) null else host.name)) },
                    icon = Icons.Outlined.Dns,
                    iconTint = MottyColors.host(host.name),
                )
            }
        }
    }
}

private enum class FilterMenu { CLOSED, ROOT, HOST, AGENT }

/**
 * Spaces: per host its header (multiplexers, + for a new workspace), the open terminal if Spaces
 * does not list its session, the spaces with running agents (and every herdr session) as cards,
 * and the rest folded into one "inactive" card. Machines sit on the plain app background, a gray
 * divider between them; every session is a gray card. Machine and session rows share one look: icon,
 * name, then what it is in plain text ("tmux · herdr", "herdr").
 * Without [showAgents] (the Terminals view) only terminals are listed: every session as a card,
 * herdr workspaces with all their tabs, no agents.
 *
 * Machines, sessions and workspaces fold like an accordion: a tap on their row opens or closes it,
 * a long-press opens the menu (not for machines). [toggled] holds the keys whose state differs from
 * the default (machines and sessions open, worker workspaces closed, see [isOpen]).
 */
fun LazyListScope.spacesItems(
    hosts: List<SpacesHost>,
    workspaces: List<Workspace>,
    agentsIn: (Workspace) -> List<Agent>,
    live: LiveSpace?,
    filter: SpacesFilter,
    inactiveOpen: Set<String>,
    onToggleInactive: (String) -> Unit,
    toggled: Set<String>,
    onToggle: (String) -> Unit,
    actions: SpacesActions,
    showAgents: Boolean = true,
) {
    fun open(key: String, default: Boolean = true) = isOpen(key, default, toggled)
    fun visibleAgents(space: Workspace) = if (!showAgents) emptyList() else agentsIn(space).filter { agent ->
        filter.kind == null || agent.kind == filter.kind
    }
    var firstHost = true
    for (host in hosts) {
        if (filter.host != null && filter.host != host.name) continue
        val spaces = workspaces.filter { it.host == host.name }
        // A herdr session always shows its tree; the Terminals view shows every session.
        val (active, inactive) = spaces.partition { space ->
            !showAgents || space.herdr.isNotEmpty() || agentsIn(space).any { it.state != AgentState.IDLE } || live?.shows(space) == true
        }
        val liveHere = live?.takeIf { it.host == host.name }
        if (!firstHost) {
            item(key = "space-divider-${host.name}") { RowDivider(Modifier.padding(end = 16.dp, top = 10.dp).testTag("space-divider-${host.name}")) }
        }
        firstHost = false
        val hostOpen = open(hostKey(host.name))
        item(key = "space-host-${host.name}") {
            SpacesHostHeader(host, open = hostOpen, onToggle = { onToggle(hostKey(host.name)) }, onNew = { actions.newWorkspace(host.name, it) })
        }
        if (!hostOpen) continue
        // Only a shell or a session Spaces does not list gets a card of its own; a listed session is the open one without a mark.
        if (liveHere != null && spaces.none { liveHere.shows(it) }) {
            item(key = "space-live-${host.name}") { LiveSpaceCard(liveHere, actions) }
        }
        for (space in active) {
            item(key = "space-${space.key}") {
                SpaceCard(
                    space,
                    visibleAgents(space),
                    agentsIn(space),
                    showAgents = showAgents,
                    actions = actions,
                    open = open(sessionKey(space)),
                    onToggle = { onToggle(sessionKey(space)) },
                    isWorkspaceOpen = { workspace -> open(workspaceKey(space, workspace), default = !workspace.isWorker) },
                    onToggleWorkspace = { workspace -> onToggle(workspaceKey(space, workspace)) },
                )
            }
        }
        if (inactive.isNotEmpty() && filter.showInactive) {
            item(key = "space-inactive-${host.name}") {
                InactiveSpacesCard(inactive, agentsIn, open = host.name in inactiveOpen, onToggle = { onToggleInactive(host.name) }, onOpen = actions.openSpace, menu = actions.menu, tag = "space-inactive-${host.name}")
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

/** Where the icon of a session's rows sits, from the card's left edge: the session icon, its agents and its terminal chip line up. */
private val SESSION_ICON_INSET = 18.dp

/** Where the icon of a workspace's rows sits, from the workspace block's left edge: the workspace icon, its agents and its terminal chips line up. */
private val WORKSPACE_ICON_INSET = 10.dp

/** The space left of the icon in a terminal chip in Spaces, so the chip's icon can sit on the same line as the rows' icons. */
private val CHIP_PADDING = 6.dp

/** The gap between the edge of a row and the accent frame around herdr's focused pane. */
private val ROW_FRAME_MARGIN = 4.dp

/** The keys of the folding state of machines, sessions and workspaces; see [isOpen]. */
internal fun hostKey(host: String) = "host:$host"

internal fun sessionKey(space: Workspace) = "session:${space.key}"

internal fun workspaceKey(space: Workspace, workspace: HerdrSpace) = "workspace:${space.key}/${workspace.id}"

/** Whether a row is open: its [default] turned around when its key is in [toggled]. */
internal fun isOpen(key: String, default: Boolean, toggled: Set<String>): Boolean =
    default != (key in toggled)

/** The arrow of a foldable row: down when open, right when closed. [name] says which row it folds. */
@Composable
private fun Chevron(open: Boolean, name: String, tag: String, modifier: Modifier = Modifier) {
    Icon(
        if (open) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = if (open) "Collapse $name" else "Expand $name",
        tint = MottyColors.textSecondary,
        modifier = modifier.size(20.dp).testTag(tag),
    )
}

/**
 * The look machine and session rows share: the icon saying what it is, the name in bold, then the
 * kind in grey monospace ("tmux · herdr" for a machine, "herdr" for a session). [kindTag] tags the text.
 */
@Composable
internal fun NameLine(icon: ImageVector, iconTint: Color, name: String, kind: String, kindTag: String, modifier: Modifier = Modifier) {
    NameLine(name, kind, kindTag, modifier) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
    }
}

/** [NameLine] with any [leading] glyph, e.g. an agent's product icon. */
@Composable
internal fun NameLine(
    name: String,
    kind: String,
    kindTag: String,
    modifier: Modifier = Modifier,
    nameWeight: FontWeight = FontWeight.SemiBold,
    leading: @Composable () -> Unit,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        leading()
        Spacer(Modifier.width(8.dp))
        Text(name, style = MottyType.rowTitle.copy(fontWeight = nameWeight), color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(8.dp))
        MetaText(kind, Modifier.testTag(kindTag))
    }
}

/** Host name in bold with its server glyph and its multiplexers; + opens the new-workspace menu. */
@Composable
private fun SpacesHostHeader(host: SpacesHost, open: Boolean, onToggle: () -> Unit, onNew: (multiplexer: String) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var submenu by remember { mutableStateOf<String?>(null) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 6.dp).testTag("space-host-${host.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NameLine(Icons.Outlined.Dns, MottyColors.host(host.name), host.name, host.multiplexers.joinToString(" · "), "space-host-kind", Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        // The + is rightmost, the chevron directly left of it.
        Chevron(open, host.name, "space-chevron-${hostKey(host.name)}")
        Spacer(Modifier.width(8.dp))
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

/** The open terminal when Spaces does not list its session: tap returns to it, long-press offers settings and Close. */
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
                    NameLine(sessionIcon(live.multiplexer), MottyColors.textSecondary, live.name, live.multiplexer ?: "shell", "space-session-kind", Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    StatusDot(if (live.connected) MottyColors.ok else MottyColors.attention)
                }
                MetaText("${live.transport} · ${if (live.connected) "connected" else "reconnecting"}", Modifier.padding(start = 26.dp, top = 3.dp))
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

/** The icon of a tmux or herdr session; a plain shell ([multiplexer] null) gets the terminal glyph. */
internal fun sessionIcon(multiplexer: String?): ImageVector = if (multiplexer == null) Icons.Outlined.Terminal else Icons.Outlined.ViewColumn

/**
 * A tmux or herdr session as a gray card: its chevron, icon, name and kind, then a herdr session's
 * workspaces, or a tmux session's terminal chip and agents. A tap folds the card, a long-press (or
 * the three-dot button) opens the session's menu; [allAgents] also counts agents the filter hides.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpaceCard(
    space: Workspace,
    agents: List<Agent>,
    allAgents: List<Agent>,
    showAgents: Boolean,
    actions: SpacesActions,
    open: Boolean,
    onToggle: () -> Unit,
    isWorkspaceOpen: (HerdrSpace) -> Boolean,
    onToggleWorkspace: (HerdrSpace) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val node = SpaceNode.session(space, allAgents)
    SpaceSurface(Modifier.testTag("space-card-${space.key}")) {
        Column {
            Box {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = onToggle, onLongClick = { menu = true })
                        .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 6.dp)
                        .testTag("space-session-${space.key}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The name keeps the line with its kind; the meta goes below, so a narrow phone still shows both.
                    Column(Modifier.weight(1f)) {
                        NameLine(sessionIcon(space.multiplexer), MottyColors.textSecondary, space.name, space.multiplexer, "space-session-kind")
                        spaceMeta(space)?.let { MetaText(it, Modifier.padding(start = 26.dp, top = 3.dp)) }
                    }
                    InlineRow(gap = 4.dp) {
                        if (showAgents && allAgents.isNotEmpty()) {
                            Icon(Icons.Outlined.SmartToy, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(16.dp))
                            val working = agents.count { it.state == AgentState.WORKING }
                            if (working > 0) AgentStateIndicator(AgentState.WORKING)
                            Text(agents.size.toString(), style = MottyType.rowSubtitle, color = MottyColors.text)
                        }
                        SpaceMenuButton(node, { menu = true }, Modifier.testTag("space-menu-${space.key}"))
                    }
                    Spacer(Modifier.width(4.dp))
                    Chevron(open, space.name, "space-chevron-${sessionKey(space)}")
                }
                SpaceMenu(node, expanded = menu, onDismiss = { menu = false }, actions = actions.menu)
            }
            if (open) {
                if (space.herdr.isNotEmpty()) {
                    HerdrSpaceTree(space, agents, allAgents, showAgents, actions, isWorkspaceOpen, onToggleWorkspace)
                } else {
                    // A session without workspaces: its terminal is the tab that attaches it.
                    Row(Modifier.fillMaxWidth().padding(start = SESSION_ICON_INSET - CHIP_PADDING, end = 18.dp, bottom = 4.dp)) {
                        TabChip(
                            "terminal",
                            selected = false,
                            onClick = { actions.openSpace(space) },
                            onLongClick = { menu = true },
                            modifier = Modifier.testTag("space-open-${space.key}"),
                            horizontalPadding = CHIP_PADDING,
                        )
                    }
                    for (agent in agents) SpaceAgentRow(agent, tab = null, actions = actions, iconInset = SESSION_ICON_INSET)
                }
            }
            Spacer(Modifier.size(6.dp))
        }
    }
}

/**
 * An agent as a row: its icon, its session title (or prompt) on one line, below what it does
 * (status · model · tab), its age and state dot on the right. Long-press opens its menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpaceAgentRow(agent: Agent, tab: String?, actions: SpacesActions, iconInset: Dp, framed: Boolean = false) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ROW_FRAME_MARGIN, vertical = 1.dp)
                .clip(MottyShapes.small)
                .focusFrame(framed, MottyShapes.small)
                .combinedClickable(onClick = { actions.openAgent(agent) }, onLongClick = { menu = true })
                .padding(start = iconInset - ROW_FRAME_MARGIN - FocusFrameWidth, end = 14.dp, top = 7.dp, bottom = 7.dp)
                .testTag("space-agent-${agent.id}"),
            verticalAlignment = Alignment.Top,
        ) {
            AgentAvatar(agent.kind, Modifier.padding(top = 1.dp), size = 20.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(agent.title, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // motty-host reports no context usage, so real agents show only their model.
                val model = when {
                    agent.live != null -> agent.model.ifEmpty { agent.kind.label }
                    else -> "${agent.model} · ${100 - agent.context} % left"
                }
                val status = if (agent.state == AgentState.NEEDS_YOU) "wants you" else agent.state.label.lowercase()
                MetaText(
                    listOfNotNull(status, model, tab?.let { "tab $it" }).joinToString(" · "),
                    color = if (agent.state == AgentState.NEEDS_YOU) MottyColors.attention else MottyColors.textSecondary,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                MetaText(ago(agent.minutesAgo))
                AgentStateIndicator(agent.state, Modifier.padding(top = 6.dp))
            }
        }
        AgentPopover(agent, expanded = menu, onDismiss = { menu = false }, onReply = actions.reply)
    }
}

/** An agent only herdr sees in a pane (no motty-host hook): its icon and name; a tap opens its pane. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeenAgentRow(space: Workspace, seen: WorkspaceAgent.Seen, actions: SpacesActions, iconInset: Dp, framed: Boolean) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ROW_FRAME_MARGIN, vertical = 1.dp)
                .clip(MottyShapes.small)
                .focusFrame(framed, MottyShapes.small)
                .combinedClickable(
                    onClick = { actions.openHerdr(space, SessionTarget.Herdr(space.name, pane = seen.pane.id)) },
                    onLongClick = { menu = true },
                )
                .padding(start = iconInset - ROW_FRAME_MARGIN - FocusFrameWidth, end = 14.dp, top = 7.dp, bottom = 7.dp)
                .testTag("space-herdr-pane-${space.name}-${seen.pane.id}"),
            verticalAlignment = Alignment.Top,
        ) {
            AgentAvatar(seen.name, Modifier.padding(top = 1.dp), size = 20.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(seen.pane.label.ifEmpty { agentKindOf(seen.name)?.label ?: seen.name }, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MetaText(listOfNotNull("seen by herdr", seen.tab?.let { "tab $it" }).joinToString(" · "))
            }
        }
        SpaceMenu(SpaceNode.herdrPane(space, seen.pane, null), expanded = menu, onDismiss = { menu = false }, actions = actions.menu)
    }
}

/**
 * A herdr session's workspaces in its card. Each workspace is a block with a thin frame: its icon
 * and label (menu and chevron on the right), below it the terminal tabs as a row of chips, then its
 * agents one per row, their icons on the workspace icon's line. Only the row of the pane herdr has
 * focused, a terminal chip or an agent, has the accent-colored frame. A worker's workspace (label
 * "└ …") sits one step in, its └ in front of the whole block, so its header, tabs and agents share
 * the indent. A tab with an agent is listed through its agent. Without [showAgents] every tab is a
 * chip and no agent is listed. A tap on the header folds the workspace, a long-press or the three
 * dots open its menu; a tap on a tab or agent opens it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HerdrSpaceTree(
    space: Workspace,
    agents: List<Agent>,
    allAgents: List<Agent>,
    showAgents: Boolean,
    actions: SpacesActions,
    isWorkspaceOpen: (HerdrSpace) -> Boolean,
    onToggleWorkspace: (HerdrSpace) -> Unit,
) {
    for (workspace in space.herdr) {
        key(workspace.id) {
            var menu by remember { mutableStateOf(false) }
            val node = SpaceNode.herdrWorkspace(space, workspace, allAgents)
            val open = isWorkspaceOpen(workspace)
            val listed = if (showAgents) workspace.agents(allAgents, agents) else emptyList()
            val focusedRow = workspace.focusedRow(allAgents, if (showAgents) listed else null)
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                if (workspace.isWorker) {
                    Box(Modifier.width(22.dp).height(44.dp), contentAlignment = Alignment.Center) {
                        Text(
                            HerdrSpace.WORKER_MARK,
                            fontSize = 18.sp,
                            color = MottyColors.textSecondary,
                            modifier = Modifier.testTag("space-herdr-worker-${space.name}-${workspace.id}"),
                        )
                    }
                }
                // Every workspace has the same thin frame; the focus is marked on a row inside, not here.
                Column(
                    Modifier
                        .weight(1f)
                        .clip(MottyShapes.small)
                        .border(1.dp, MottyColors.separator, MottyShapes.small)
                        .padding(bottom = 4.dp),
                ) {
                    Box {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .combinedClickable(onClick = { onToggleWorkspace(workspace) }, onLongClick = { menu = true })
                                .padding(start = WORKSPACE_ICON_INSET, end = 8.dp, top = 2.dp, bottom = 2.dp)
                                .testTag("space-herdr-workspace-${space.name}-${workspace.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.GridView, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(16.dp).testTag("space-herdr-workspace-icon-${space.name}-${workspace.id}"))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                workspace.displayName,
                                style = MottyType.rowTitle,
                                color = MottyColors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                            )
                            // Folded, the header still says whether an agent in it works or waits for you.
                            val hooked = listed.filterIsInstance<WorkspaceAgent.Hooked>()
                            if (!open && listed.isNotEmpty()) {
                                InlineRow(gap = 4.dp, modifier = Modifier.testTag("space-herdr-workspace-agents-${space.name}-${workspace.id}")) {
                                    Icon(Icons.Outlined.SmartToy, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(16.dp))
                                    hooked.minOfOrNull { it.agent.state }?.let { AgentStateIndicator(it) }
                                    Text(listed.size.toString(), style = MottyType.rowSubtitle, color = MottyColors.text)
                                }
                            }
                            SpaceMenuButton(node, { menu = true }, Modifier.padding(start = 4.dp).testTag("space-herdr-workspace-menu-${space.name}-${workspace.id}"), size = 36.dp)
                            Spacer(Modifier.width(4.dp))
                            Chevron(open, workspace.displayName, "space-chevron-${workspaceKey(space, workspace)}")
                        }
                        SpaceMenu(node, expanded = menu, onDismiss = { menu = false }, actions = actions.menu)
                    }
                    if (open) {
                        val terminals = if (showAgents) workspace.terminalTabs(allAgents) else workspace.tabs
                        if (terminals.isNotEmpty()) {
                            TerminalChips(
                                space,
                                terminals,
                                allAgents,
                                highlightActive = false,
                                onOpen = { tab -> actions.openHerdr(space, SessionTarget.Herdr(space.name, tab = tab.id)) },
                                menu = actions.menu,
                                tagPrefix = "space-herdr-tab",
                                modifier = Modifier.padding(top = 2.dp),
                                start = WORKSPACE_ICON_INSET - CHIP_PADDING,
                                markFocus = true,
                                focusedTabId = (focusedRow as? FocusedRow.Terminal)?.tabId,
                                chipPadding = CHIP_PADDING,
                            )
                        }
                        for (entry in listed) {
                            key(entry.key) {
                                when (entry) {
                                    is WorkspaceAgent.Hooked -> SpaceAgentRow(entry.agent, entry.tab, actions, WORKSPACE_ICON_INSET, framed = focusedRow == FocusedRow.Agent(entry.key))
                                    is WorkspaceAgent.Seen -> SeenAgentRow(space, entry, actions, WORKSPACE_ICON_INSET, framed = focusedRow == FocusedRow.Agent(entry.key))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Spaces without a running agent, folded into one card that opens into a list; each row has its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InactiveSpacesCard(
    spaces: List<Workspace>,
    agentsIn: (Workspace) -> List<Agent>,
    open: Boolean,
    onToggle: () -> Unit,
    onOpen: (Workspace) -> Unit,
    menu: SpaceMenuActions,
    tag: String,
) {
    val idle = spaces.sumOf { space -> agentsIn(space).size }
    SpaceSurface {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 18.dp, vertical = 14.dp).testTag(tag),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${spaces.size} inactive session${if (spaces.size == 1) "" else "s"}",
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
                    key(space.key) {
                        val agents = agentsIn(space)
                        var expanded by remember { mutableStateOf(false) }
                        val node = SpaceNode.session(space, agents)
                        Box {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(onClick = { onOpen(space) }, onLongClick = { expanded = true })
                                    .padding(start = 18.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                                    .testTag("space-open-${space.key}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                    NameLine(sessionIcon(space.multiplexer), MottyColors.textSecondary, space.name, space.multiplexer, "space-session-kind")
                                    MetaText(
                                        listOfNotNull(space.branch.ifEmpty { null }?.plus(if (space.dirty) " *" else ""), if (agents.isEmpty()) "no agents" else "${agents.size} idle").joinToString(" · "),
                                        Modifier.padding(start = 26.dp, top = 3.dp),
                                    )
                                }
                                SpaceMenuButton(node, { expanded = true }, Modifier.padding(start = 4.dp).testTag("space-menu-${space.key}"), size = 36.dp)
                            }
                            SpaceMenu(node, expanded = expanded, onDismiss = { expanded = false }, actions = menu)
                        }
                    }
                }
            }
        }
    }
}

/** Branch, changes and shells of a space; null for a live session that reports none. */
private fun spaceMeta(space: Workspace): String? {
    val dirty = if (space.dirty) " *" else ""
    val unpushed = if (space.unpushed > 0) " ↑${space.unpushed}" else ""
    val shells = when (space.shells.size) {
        0 -> null
        1 -> "1 shell"
        else -> "${space.shells.size} shells"
    }
    val branch = space.branch.ifEmpty { null }?.let { "$it$dirty$unpushed" }
    return listOfNotNull(branch, shells).joinToString(" · ").ifEmpty { null }
}
