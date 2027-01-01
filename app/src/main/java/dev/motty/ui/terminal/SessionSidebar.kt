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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material.icons.outlined.HorizontalSplit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Workspace
import dev.motty.features.agents.ago
import dev.motty.session.SessionTarget
import dev.motty.ui.agents.AgentAvatar
import dev.motty.ui.agents.KindLabel
import dev.motty.ui.agents.NodeKind
import dev.motty.ui.agents.TerminalChips
import dev.motty.ui.agents.WorkspaceAgent
import dev.motty.ui.agents.agentKindOf
import dev.motty.ui.agents.agents
import dev.motty.ui.agents.terminalTabs
import dev.motty.ui.agents.AgentPopover
import dev.motty.ui.agents.AgentStateIndicator
import dev.motty.ui.agents.ReplyDialog
import dev.motty.ui.agents.SpaceMenu
import dev.motty.ui.agents.SpaceMenuActions
import dev.motty.ui.agents.SpaceMenuButton
import dev.motty.ui.agents.SpaceNode
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PopoverBack
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.StatusDot
import dev.motty.ui.design.Text
import dev.motty.ui.design.previewToast

/** What the live session is, for the top of the sidebar. */
data class LiveTarget(val host: String, val session: SessionTarget?, val connected: Boolean)

/**
 * The session sidebar over the terminal: a rail of hosts, search, and Workspaces (each host's tmux
 * sessions, and herdr sessions as their tree of workspaces and tabs, with their agents, from the
 * inbox) or Inbox (agents by state). The live session and herdr's focused workspace and tab are
 * highlighted; a tap on another session, herdr workspace, tab or pane, or agent opens it.
 * Long-press opens the menu of a workspace, pane or agent. With [menu], sessions and herdr
 * workspaces, tabs and panes have the same three-dot menu as Spaces.
 */
@Composable
fun SessionSidebar(
    live: LiveTarget,
    onClose: () -> Unit,
    onOpenAgent: (Agent) -> Unit = {},
    onOpenSpace: (Workspace) -> Unit = {},
    onOpenHerdr: (Workspace, SessionTarget.Herdr) -> Unit = { _, _ -> },
    menu: SpaceMenuActions? = null,
) {
    val context = LocalContext.current
    val source = Features.inbox(context)
    var query by rememberSaveable { mutableStateOf("") }
    var inboxView by rememberSaveable { mutableStateOf(false) }
    var host by rememberSaveable { mutableStateOf(live.host) }
    var collapsed by remember { mutableStateOf(setOf<String>()) }
    var replyTo by remember { mutableStateOf<Agent?>(null) }
    BackHandler(onBack = onClose)
    val hosts = (listOf(live.host) + source.workspaces.map { it.host } + source.agents.map { it.host }).distinct()
    val liveName = live.session?.name ?: "shell"
    fun openAgent(agent: Agent) {
        onClose()
        if (agent.live != null) onOpenAgent(agent) else previewToast(context, "jump to ${agent.title}")
    }
    fun openSpace(space: Workspace) {
        onClose()
        onOpenSpace(space)
    }
    fun openHerdr(space: Workspace, target: SessionTarget.Herdr) {
        onClose()
        onOpenHerdr(space, target)
    }
    // Opening from a menu leaves the sidebar too.
    val spaceMenu = menu?.let { actions -> SpaceMenuActions(open = { onClose(); actions.open(it) }, run = actions.run) }
    val matches: (Agent) -> Boolean = { query.isBlank() || it.title.contains(query, ignoreCase = true) || it.project.contains(query, ignoreCase = true) }
    Box(Modifier.fillMaxSize().testTag("sidebar")) {
        // Scrim: a tap beside the panel closes it.
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        )
        Row(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.9f)
                .widthIn(max = 440.dp)
                .clip(RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp))
                .background(MottyColors.background)
                .safeDrawingPadding(),
        ) {
            HostRail(hosts, selected = host, live = live, onSelect = { host = it })
            Column(Modifier.weight(1f).fillMaxHeight().background(MottyColors.card.copy(alpha = 0.5f))) {
                Row(Modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "Workspaces…",
                        leading = Icons.Outlined.Search,
                        shape = MottyShapes.pill,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    SegmentPill(
                        listOf(Segment("Workspaces", Icons.Outlined.GridView), Segment("Inbox", Icons.Outlined.Inbox)),
                        selected = if (inboxView) 1 else 0,
                        onSelect = { inboxView = it == 1 },
                    )
                }
                LazyColumn(Modifier.fillMaxSize().testTag("sidebar-list")) {
                    if (inboxView) {
                        for (state in listOf(AgentState.NEEDS_YOU, AgentState.DONE, AgentState.WORKING, AgentState.IDLE)) {
                            val list = source.agents.filter { !it.archived && it.state == state && it.host == host && matches(it) }
                            if (list.isEmpty()) continue
                            item(key = "state-$state") { SectionLabel(state.label) }
                            items(list, key = { "agent-${it.id}" }) { agent ->
                                SidebarAgentRow(agent, twoLines = true, onClick = { openAgent(agent) }, onReply = { replyTo = it })
                            }
                        }
                        if (source.agents.none { it.host == host }) {
                            item(key = "inbox-empty") {
                                MetaText("No agents reported from $host yet.", Modifier.padding(horizontal = 18.dp, vertical = 16.dp))
                            }
                        }
                    } else {
                        item(key = "workspaces-header") {
                            SectionLabel("Workspaces") {
                                Icon(
                                    Icons.Outlined.Add,
                                    contentDescription = "New workspace",
                                    tint = MottyColors.textSecondary,
                                    modifier = Modifier.size(20.dp).clickable { previewToast(context, "create a workspace from a folder") },
                                )
                            }
                        }
                        // The live session is listed first, a herdr one with its tree.
                        val isLive: (Workspace) -> Boolean = { it.host == live.host && it.name == liveName && it.multiplexer == live.session?.multiplexer }
                        val liveSpace = source.workspaces.firstOrNull(isLive)
                        val liveHerdr = liveSpace?.takeIf { it.herdr.isNotEmpty() }
                        if (host == live.host) {
                            val name = liveName
                            item(key = "live-node") {
                                val liveNode = if (spaceMenu != null && liveSpace != null) SpaceNode.session(liveSpace, source.agentsIn(liveSpace)) else null
                                WorkspaceNode(name, kind = live.session?.multiplexer?.let { NodeKind.session(it) } ?: NodeKind.SHELL, openHere = true, meta = null, open = name !in collapsed, onToggle = {
                                    collapsed = if (name in collapsed) collapsed - name else collapsed + name
                                }, menu = { open, dismiss ->
                                    if (liveNode != null && spaceMenu != null) SpaceMenu(liveNode, open, dismiss, spaceMenu) else WorkspaceMenu(name, open, dismiss)
                                }, menuButton = liveNode?.let { "sidebar-menu-live" })
                            }
                            if (name !in collapsed && liveHerdr != null) {
                                herdrTree(liveHerdr, source.agentsIn(liveHerdr), matches, ::openHerdr, ::openAgent, spaceMenu) { replyTo = it }
                            } else if (name !in collapsed) {
                                item(key = "live-pane") {
                                    PaneRow("terminal", live = true, connected = live.connected, onClick = onClose)
                                }
                                val liveAgents = source.agents.filter { it.host == host && it.live?.herdr == null && it.live?.tmuxSession == name && matches(it) }
                                items(liveAgents, key = { "live-${it.id}" }) { agent ->
                                    SidebarAgentRow(agent, twoLines = false, onClick = { openAgent(agent) }, onReply = { replyTo = it })
                                }
                            }
                        }
                        for (space in source.workspaces.filter { it.host == host && !isLive(it) }) {
                            val agents = source.agentsIn(space).filter(matches)
                            val visible = query.isBlank() || space.name.contains(query, ignoreCase = true) || agents.isNotEmpty()
                            if (!visible) continue
                            val open = space.key !in collapsed
                            item(key = "space-${space.key}") {
                                WorkspaceNode(space.name, kind = NodeKind.session(space.multiplexer), meta = spaceMeta(space), open = open, onOpen = { openSpace(space) }, onToggle = {
                                    collapsed = if (space.key in collapsed) collapsed - space.key else collapsed + space.key
                                }, menu = { expanded, dismiss ->
                                    if (spaceMenu != null) SpaceMenu(SpaceNode.session(space, source.agentsIn(space)), expanded, dismiss, spaceMenu) else WorkspaceMenu(space.name, expanded, dismiss)
                                }, menuButton = spaceMenu?.let { "sidebar-menu-${space.key}" })
                            }
                            if (!open) continue
                            if (space.herdr.isNotEmpty()) {
                                herdrTree(space, source.agentsIn(space), matches, ::openHerdr, ::openAgent, spaceMenu) { replyTo = it }
                                continue
                            }
                            items(agents, key = { "space-${space.key}-${it.id}" }) { agent ->
                                SidebarAgentRow(agent, twoLines = false, onClick = { openAgent(agent) }, onReply = { replyTo = it })
                            }
                            items(space.shells, key = { "shell-${space.key}-$it" }) { shell ->
                                PaneRow(shell, live = false, connected = true, onClick = { openSpace(space) })
                            }
                        }
                    }
                }
            }
        }
    }
    replyTo?.let { agent -> ReplyDialog(agent, onDismiss = { replyTo = null }) }
}

/**
 * A herdr session's workspaces. Each workspace row carries its label and herdr's focus; below it
 * its terminal tabs as a row of chips (the focused workspace's active tab light), then its agents
 * one per row, with the tab they run in. A tab with an agent is listed through its agent. A tap
 * focuses that workspace, tab or pane through [onOpen]; with [menu] each row has its three-dot
 * menu. [agents] are all the session's agents, [matches] the shown ones.
 */
private fun LazyListScope.herdrTree(
    space: Workspace,
    agents: List<Agent>,
    matches: (Agent) -> Boolean,
    onOpen: (Workspace, SessionTarget.Herdr) -> Unit,
    onAgent: (Agent) -> Unit,
    menu: SpaceMenuActions?,
    onReply: (Agent) -> Unit,
) {
    for (workspace in space.herdr) {
        item(key = "herdr-${space.key}-${workspace.id}") {
            MenuTreeRow(
                node = menu?.let { SpaceNode.herdrWorkspace(space, workspace, agents) },
                menu = menu,
                icon = Icons.Outlined.GridView,
                title = workspace.label,
                kind = NodeKind.WORKSPACE,
                highlighted = workspace.focused,
                onClick = { onOpen(space, SessionTarget.Herdr(space.name, workspace = workspace.id)) },
                tag = "herdr-workspace-${space.name}-${workspace.id}",
                meta = if (workspace.focused) "focused" else null,
            )
        }
        val terminals = workspace.terminalTabs(agents)
        if (terminals.isNotEmpty()) {
            item(key = "herdr-${space.key}-${workspace.id}-terminals") {
                TerminalChips(
                    space,
                    terminals,
                    agents,
                    highlightActive = workspace.focused,
                    onOpen = { tab -> onOpen(space, SessionTarget.Herdr(space.name, tab = tab.id)) },
                    menu = menu,
                    tagPrefix = "herdr-tab",
                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                    start = 48.dp,
                )
            }
        }
        for (entry in workspace.agents(agents, agents.filter(matches))) {
            item(key = "herdr-${space.key}-agent-${entry.key}") {
                when (entry) {
                    is WorkspaceAgent.Hooked -> SidebarAgentRow(entry.agent, twoLines = false, onClick = { onAgent(entry.agent) }, onReply = onReply, indent = 48.dp, tab = entry.tab)
                    is WorkspaceAgent.Seen -> MenuTreeRow(
                        node = menu?.let { SpaceNode.herdrPane(space, entry.pane, null) },
                        menu = menu,
                        icon = null,
                        leading = { AgentAvatar(entry.name, size = 18.dp) },
                        title = entry.pane.label.ifEmpty { agentKindOf(entry.name)?.label ?: entry.name },
                        highlighted = false,
                        onClick = { onOpen(space, SessionTarget.Herdr(space.name, pane = entry.pane.id)) },
                        tag = "herdr-pane-${space.name}-${entry.pane.id}",
                        indent = 48.dp,
                        meta = listOfNotNull("seen by herdr", entry.tab?.let { "tab $it" }).joinToString(" · "),
                    )
                }
            }
        }
    }
}

/** A herdr row with its three-dot menu (and long-press), or a plain row without [node]. */
@Composable
private fun MenuTreeRow(
    node: SpaceNode?,
    menu: SpaceMenuActions?,
    icon: ImageVector?,
    title: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    tag: String,
    indent: Dp = 38.dp,
    meta: String? = null,
    leading: (@Composable () -> Unit)? = null,
    kind: NodeKind? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TreeRow(
            icon = icon,
            title = title,
            kind = kind,
            highlighted = highlighted,
            onClick = onClick,
            onLongClick = { if (node != null) expanded = true },
            modifier = Modifier.testTag(tag),
            leading = leading,
            indent = indent,
            meta = meta,
            metaBelow = kind != null || meta != null,
            trailing = {
                if (node != null) SpaceMenuButton(node, { expanded = true }, Modifier.padding(start = 4.dp).testTag("$tag-menu"))
            },
        )
        if (node != null && menu != null) SpaceMenu(node, expanded, onDismiss = { expanded = false }, actions = menu)
    }
}

/** The left rail: a rounded server tile per host with its name, green when selected. */
@Composable
private fun HostRail(hosts: List<String>, selected: String, live: LiveTarget, onSelect: (String) -> Unit) {
    Column(
        Modifier.fillMaxHeight().padding(vertical = 12.dp, horizontal = 8.dp).width(64.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (name in hosts) {
            val isSelected = name == selected
            Column(
                Modifier.clip(MottyShapes.small).clickable { onSelect(name) }.padding(4.dp).testTag("rail-$name"),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(MottyShapes.card)
                            .background(if (isSelected) MottyColors.accentContainer else MottyColors.card),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Dns, contentDescription = null, tint = if (isSelected) MottyColors.accent else MottyColors.text, modifier = Modifier.size(24.dp))
                    }
                    val online = name != live.host || live.connected
                    StatusDot(if (online) MottyColors.ok else MottyColors.attention, Modifier.align(Alignment.BottomEnd), size = 10.dp)
                }
                Text(
                    name,
                    color = if (isSelected) MottyColors.accent else MottyColors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** A workspace in the tree: chevron, bold name, branch; long-press (or [menuButton]'s three dots) opens its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkspaceNode(
    name: String,
    kind: NodeKind,
    meta: String?,
    open: Boolean,
    onToggle: () -> Unit,
    menu: @Composable (expanded: Boolean, onDismiss: () -> Unit) -> Unit,
    onOpen: (() -> Unit)? = null,
    menuButton: String? = null,
    openHere: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onToggle, onLongClick = { expanded = true })
                .padding(start = 12.dp, end = if (menuButton != null) 8.dp else 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (open) Icons.Filled.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            // The sidebar is narrow: the name keeps the whole line, what it is goes below.
            Column(Modifier.weight(1f)) {
                Text(name, style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    KindLabel(kind)
                    if (openHere) {
                        Spacer(Modifier.width(4.dp))
                        KindLabel(NodeKind.OPEN, highlighted = true)
                    }
                    if (meta != null) {
                        Spacer(Modifier.width(8.dp))
                        MetaText(meta)
                    }
                }
            }
            if (onOpen != null) {
                Icon(
                    Icons.Outlined.Terminal,
                    contentDescription = "Open $name",
                    tint = MottyColors.textSecondary,
                    modifier = Modifier.size(20.dp).clickable(onClick = onOpen),
                )
            }
            if (menuButton != null) {
                Spacer(Modifier.width(4.dp))
                Box(Modifier.size(32.dp).clip(CircleShape).clickable { expanded = true }.testTag(menuButton), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More for $name", tint = MottyColors.textSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }
        menu(expanded) { expanded = false }
    }
}

/** Long-press menu of a workspace, with a Git submenu (sample actions). */
@Composable
private fun WorkspaceMenu(name: String, expanded: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var git by remember { mutableStateOf(false) }
    fun run(action: String) {
        git = false
        onDismiss()
        previewToast(context, action)
    }
    PopoverMenu(expanded = expanded, onDismissRequest = { git = false; onDismiss() }) {
        if (git) {
            PopoverBack("Git") { git = false }
            PopoverItem("Pull", { run("git pull in $name") }, Icons.Outlined.CloudDownload, inactive = true)
            PopoverItem("Push", { run("git push in $name") }, Icons.Outlined.CloudUpload, inactive = true)
            PopoverItem("Fetch", { run("git fetch in $name") }, Icons.Outlined.Refresh, inactive = true)
            PopoverItem("Branches…", { run("pick a branch of $name") }, Icons.AutoMirrored.Outlined.CallSplit, inactive = true)
        } else {
            PopoverItem("Agent…", { run("start an agent in $name") }, Icons.Outlined.AutoAwesome, inactive = true)
            PopoverItem("New tab", { run("open a new tab in $name") }, Icons.Outlined.Add, inactive = true)
            PopoverItem("Git", { git = true }, submenu = true, leading = Icons.AutoMirrored.Outlined.CallSplit, inactive = true)
            PopoverItem("Rename…", { run("rename $name") }, Icons.Outlined.Edit, inactive = true)
            PopoverGap()
            PopoverItem("Close workspace", { run("close $name") }, Icons.Filled.Close, destructive = true, inactive = true)
        }
    }
}

/** A shell pane in the tree; the live one is highlighted. Long-press opens split and close. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaneRow(name: String, live: Boolean, connected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    fun run(action: String) {
        menu = false
        previewToast(context, action)
    }
    Box {
        TreeRow(
            icon = Icons.Outlined.Terminal,
            title = name,
            highlighted = live,
            onClick = onClick,
            onLongClick = { menu = true },
            modifier = if (live) Modifier.testTag("sidebar-live") else Modifier,
            trailing = { if (live) StatusDot(if (connected) MottyColors.ok else MottyColors.attention) },
        )
        PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
            PopoverItem("Split right", { run("split $name to the right") }, Icons.Outlined.VerticalSplit, inactive = true)
            PopoverItem("Split down", { run("split $name downwards") }, Icons.Outlined.HorizontalSplit, inactive = true)
            PopoverItem("Rename…", { run("rename $name") }, Icons.Outlined.Edit, inactive = true)
            PopoverGap()
            PopoverItem("Close pane", { run("close $name") }, Icons.Filled.Close, destructive = true, inactive = true)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TreeRow(
    icon: ImageVector?,
    title: String,
    highlighted: Boolean,
    kind: NodeKind? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    indent: Dp = 38.dp,
    meta: String? = null,
    metaBelow: Boolean = kind != null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(if (highlighted) MottyColors.accentContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = indent, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) leading() else if (icon != null) Icon(icon, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        if (metaBelow) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (kind != null) KindLabel(kind, Modifier.padding(end = 8.dp))
                    if (meta != null) MetaText(meta)
                }
            }
        } else {
            Text(title, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (meta != null) MetaText(meta)
        }
        trailing()
    }
}

/** An agent in the tree (one line) or in the inbox (with project and model); long-press opens its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarAgentRow(agent: Agent, twoLines: Boolean, onClick: () -> Unit, onReply: (Agent) -> Unit, indent: Dp = 38.dp, tab: String? = null) {
    var menu by remember { mutableStateOf(false) }
    Box {
        if (twoLines) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(onClick = onClick, onLongClick = { menu = true })
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("sidebar-agent-${agent.id}"),
                verticalAlignment = Alignment.Top,
            ) {
                AgentAvatar(agent.kind, Modifier.padding(top = 2.dp), size = 20.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        agent.title,
                        style = MottyType.rowTitle,
                        color = MottyColors.text,
                        fontStyle = if (agent.state == AgentState.IDLE) FontStyle.Italic else FontStyle.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    MetaText(if (agent.live != null) listOf(agent.project, agent.model).filter { it.isNotEmpty() }.joinToString("  ·  ") else "${agent.project}  ·  ${agent.model} ${agent.context}%")
                }
                Column(horizontalAlignment = Alignment.End) {
                    MetaText(ago(agent.minutesAgo))
                    AgentStateIndicator(agent.state, Modifier.padding(top = 6.dp))
                }
            }
        } else {
            TreeRow(
                icon = null,
                title = agent.title,
                highlighted = false,
                onClick = onClick,
                onLongClick = { menu = true },
                modifier = Modifier.testTag("sidebar-agent-${agent.id}"),
                leading = { AgentAvatar(agent.kind, size = 18.dp) },
                indent = indent,
                // In a herdr tree the tab goes below the title, which keeps the narrow line.
                meta = tab?.let { "tab $it · ${ago(agent.minutesAgo)}" },
                metaBelow = tab != null,
                trailing = {
                    if (tab == null) {
                        MetaText(ago(agent.minutesAgo))
                        Spacer(Modifier.width(8.dp))
                    }
                    AgentStateIndicator(agent.state)
                },
            )
        }
        AgentPopover(agent, expanded = menu, onDismiss = { menu = false }, onReply = onReply)
    }
}

private fun spaceMeta(space: Workspace): String? =
    space.branch.ifEmpty { null }?.let { it + (if (space.dirty) " *" else "") + (if (space.unpushed > 0) " ↑${space.unpushed}" else "") }
