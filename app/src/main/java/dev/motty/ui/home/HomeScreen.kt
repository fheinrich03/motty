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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import dev.motty.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.motty.MottyViewModel
import dev.motty.data.HomeStyle
import android.content.Context
import dev.motty.agents.LiveAgentSource
import dev.motty.agents.SpaceCommand
import dev.motty.agents.SpaceItem
import dev.motty.ui.agents.SpaceMenuActions
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.Workspace
import dev.motty.features.agents.chief
import dev.motty.features.agents.needsYouCount
import dev.motty.features.chat.ChatTarget
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.session.LinkState
import dev.motty.session.SessionTarget
import dev.motty.ui.agents.InboxGrouping
import dev.motty.ui.agents.LiveSpace
import dev.motty.ui.agents.ReplyDialog
import dev.motty.ui.agents.SpacesActions
import dev.motty.ui.agents.SpacesFilter
import dev.motty.ui.agents.SpacesFilterBar
import dev.motty.ui.agents.SpacesHost
import dev.motty.ui.agents.UsageRing
import dev.motty.ui.agents.inboxItems
import dev.motty.ui.agents.inboxNotes
import dev.motty.push.AgentNotifier
import dev.motty.ui.design.Refreshable
import dev.motty.ui.agents.spacesItems
import dev.motty.ui.design.AccentFab
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.PrimaryButton
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.StatusDot
import dev.motty.ui.design.previewToast
import dev.motty.ui.settings.HostRow
import dev.motty.data.AppSettings
import dev.motty.ui.settings.transport

/** Home in the style chosen under Settings › Home. */
@Composable
fun HomeScreen(model: MottyViewModel) {
    val view = LocalView.current
    val keepScreenOn = AppSettings.keepScreenOn.value
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    when (model.homeStyle) {
        HomeStyle.TERMINAL -> TerminalHome(model)
        HomeStyle.AGENT -> AgentHome(model)
    }
}

/** What tapping an agent opens, chosen under Settings › Home › Tapping an agent. */
enum class TapOpens(val label: String, val hint: String) {
    DETAILS("Details first", "The agent's details in a sheet"),
    SESSION("Straight to the session", "Its terminal or Chat View"),
    SMART("Smart", "Details for approvals and questions, otherwise the session"),
    HOME("Home", "Approvals and inbox rows open details; other notifications open Home"),
    ;

    companion object {
        val current: TapOpens get() = entries.getOrElse(AppSettings.tapOpens.value) { SMART }
    }
}

/**
 * Opens an agent: its details sheet, or its session. A real agent's session is its tmux session;
 * sample agents have no terminal of their own, so theirs is Chat View.
 */
fun openAgent(model: MottyViewModel, context: Context, agent: Agent) {
    val details = when (TapOpens.current) {
        TapOpens.DETAILS, TapOpens.HOME -> true
        TapOpens.SESSION -> false
        TapOpens.SMART -> agent.ask != null
    }
    when {
        details -> model.nav.sheet = Sheet.AgentDetail(agent.id)
        agent.live != null && agent.kind == AgentKind.CLAUDE && AppSettings.showAsChat.value -> openAgentChat(model, agent)
        agent.live != null -> openAgentTerminal(model, context, agent)
        else -> model.nav.push(Route.Chat(agent.id))
    }
}

/** Opens Chat View on a real Claude Code agent's pane. */
fun openAgentChat(model: MottyViewModel, agent: Agent) {
    val live = agent.live ?: return
    model.nav.sheet = null
    val target = live.herdr?.let { ChatTarget(live.hostId, pane = it.pane, herdrSession = it.session) }
        ?: ChatTarget(live.hostId, tmuxSession = live.tmuxSession, pane = live.pane)
    model.nav.push(Route.Chat(agent.id, target))
}

/** Opens the terminal at a real agent's tmux or herdr session, with its pane selected first. */
fun openAgentTerminal(model: MottyViewModel, context: Context, agent: Agent) {
    val live = agent.live ?: return
    model.nav.sheet = null
    val herdr = live.herdr
    // The link focuses the pane again if the session was not attached yet and the focus failed.
    val link = if (herdr != null) {
        AgentNotifier.herdrLink(live.hostId, SessionTarget.Herdr(herdr.session, herdr.workspace, herdr.tab, herdr.pane))
    } else {
        AgentNotifier.deepLink(live.hostId, live.tmuxSession)
    }
    val open = { model.openLink(link) }
    val inbox = Features.inbox(context) as? LiveAgentSource
    if (inbox != null) inbox.focusThenOpen(agent, open) else open()
}

/**
 * Opens a tmux session, or a herdr session at [target]'s workspace, tab or pane, on the saved host
 * named [hostLabel]. herdr is focused over SSH first, which also switches a terminal that shows the
 * session already (the link alone would only show it); then the link attaches or shows it.
 */
fun openSession(model: MottyViewModel, context: Context, hostLabel: String, target: SessionTarget): Boolean {
    val host = model.hosts.firstOrNull { it.label == hostLabel } ?: return false
    model.nav.sheet = null
    when (target) {
        is SessionTarget.Tmux -> model.openLink(AgentNotifier.deepLink(host.id, target.name))
        is SessionTarget.Herdr -> {
            val open = { model.openLink(AgentNotifier.herdrLink(host.id, target)) }
            val inbox = Features.inbox(context) as? LiveAgentSource
            if (inbox != null) inbox.focusHerdrThenOpen(host.id, target, open) else open()
        }
    }
    return true
}

/**
 * The Spaces and sidebar menus: open a node, or run a command on its host. Killing the session the
 * terminal shows ends the terminal first (its reconnect would start the session again); renaming
 * it keeps the terminal on it; a new window, workspace or tab opens in the terminal.
 */
fun spaceMenuActions(model: MottyViewModel, context: Context): SpaceMenuActions = SpaceMenuActions(
    open = { node -> if (!openSession(model, context, node.space.host, node.target)) previewToast(context, "open ${node.label} in the terminal") },
    run = run@{ node, command ->
        val host = model.hosts.firstOrNull { it.label == node.space.host }
        val inbox = Features.inbox(context) as? LiveAgentSource
        if (host == null || inbox == null) return@run previewToast(context, "change ${node.label} on ${node.space.host}")
        val attached = model.sessionHost?.id == host.id && model.sessionTarget?.sameSession(command.item.session) == true
        if (command is SpaceCommand.Kill && attached) model.disconnect()
        inbox.manage(host.id, command) { created ->
            val item = command.item
            if (command is SpaceCommand.Rename && item is SpaceItem.TmuxSession) model.renamedSession(host.id, item.name, command.name)
            if (created != null) openSession(model, context, host.label, created)
        }
    },
    newAgent = { model.nav.sheet = Sheet.NewAgent(it.key) },
)

/** Whether both name the same tmux or herdr session, whatever workspace, tab or pane they point at. */
private fun SessionTarget.sameSession(other: SessionTarget): Boolean = when (this) {
    is SessionTarget.Tmux -> other is SessionTarget.Tmux && other.name == name
    is SessionTarget.Herdr -> other is SessionTarget.Herdr && other.name == name
}

/** The session a Spaces card or sidebar node stands for. */
fun Workspace.target(): SessionTarget = if (multiplexer == "herdr") SessionTarget.Herdr(name) else SessionTarget.Tmux(name)

/** The header of both Homes: the view switch (or nothing) on the left, devices, web servers and settings on the right. */
@Composable
private fun HomeHeader(model: MottyViewModel, leading: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.weight(1f))
        if (AppSettings.headerDevices.value) HeaderIconButton(Icons.Outlined.PhoneAndroid, "Devices", { model.nav.sheet = Sheet.Devices })
        if (AppSettings.headerWebServers.value) HeaderIconButton(Icons.Outlined.Language, "Web servers", { model.nav.sheet = Sheet.WebServers })
        HeaderIconButton(Icons.Outlined.Settings, "Settings", { model.nav.push(Route.Settings) })
    }
}

/**
 * Agent-focused Home: Inbox (every agent by state) or Spaces (each host's tmux sessions with their
 * agents) and the Chief button. The open terminal shows up as a space on its host.
 */
@Composable
private fun AgentHome(model: MottyViewModel) {
    val context = LocalContext.current
    val inbox = Features.inbox(context)
    var spaces by rememberSaveable { mutableStateOf(true) }
    var idleExpanded by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by remember { mutableStateOf(SpacesFilter()) }
    var inactiveOpen by remember { mutableStateOf(setOf<String>()) }
    var replyTo by remember { mutableStateOf<Agent?>(null) }
    // Spaces groups by host label, so two saved hosts with the same label share one section.
    val savedHosts = model.hosts.distinctBy { it.label }.map { host ->
        val herdr = inbox.workspaces.any { it.host == host.label && it.multiplexer == "herdr" }
        SpacesHost(host.label, if (herdr) listOf("tmux", "herdr") else listOf("tmux"), real = true)
    }
    // Only a test's stand-in inbox reports hosts that are not saved.
    val otherHosts = inbox.workspaces.groupBy { it.host }
        .filterKeys { name -> savedHosts.none { it.name == name } }
        .map { (name, list) -> SpacesHost(name, list.map { it.multiplexer }.distinct(), real = false) }
    val hosts = savedHosts + otherHosts
    val live = model.sessionHost?.let { LiveSpace(it.label, model.sessionTarget?.name ?: "shell", it.transport(), model.connected) }
    val actions = SpacesActions(
        openAgent = { openAgent(model, context, it) },
        reply = { replyTo = it },
        newWorkspace = { hostName, multiplexer ->
            val host = model.hosts.firstOrNull { it.label == hostName }
            if (host != null) model.connect(host) else previewToast(context, "start a new $multiplexer workspace on $hostName")
        },
        openLive = { model.nav.bringToFront(Route.Terminal) },
        openSpace = { space ->
            if (!openSession(model, context, space.host, space.target())) previewToast(context, "open ${space.name} in the terminal")
        },
        openHerdr = { space, target ->
            if (!openSession(model, context, space.host, target)) previewToast(context, "open ${space.name} in the terminal")
        },
        closeLive = model::disconnect,
        toolbarSettings = { model.nav.push(Route.Toolbar) },
        menu = spaceMenuActions(model, context),
    )
    Box(Modifier.fillMaxSize().background(MottyColors.background).statusBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            HomeHeader(model) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SegmentPill(
                        listOf(Segment("Inbox", Icons.Outlined.Inbox, tag = "home-Inbox"), Segment("Spaces", Icons.Outlined.GridView, tag = "home-Spaces")),
                        selected = if (spaces) 1 else 0,
                        onSelect = { spaces = it == 1 },
                    )
                    if (inbox.needsYouCount > 0) StatusDot(MottyColors.attention, Modifier.padding(start = 8.dp).testTag("home-needs-you"))
                }
            }
            Refreshable(
                refreshing = (inbox as? LiveAgentSource)?.refreshing == true,
                onRefresh = { (inbox as? LiveAgentSource)?.pullToRefresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(Modifier.fillMaxSize().testTag("home-list"), contentPadding = PaddingValues(bottom = 128.dp)) {
                    if (!spaces) {
                        if (live != null) {
                            item(key = "inbox-live") {
                                SectionLabel("Terminal")
                                ListRow(
                                    live.host,
                                    icon = Icons.Outlined.Terminal,
                                    subtitle = "${live.transport} · ${live.name}",
                                    subtitleMono = true,
                                    onClick = actions.openLive,
                                    modifier = Modifier.testTag("live-session"),
                                    trailing = { StatusDot(if (live.connected) MottyColors.ok else MottyColors.attention) },
                                )
                            }
                        }
                        inboxItems(
                            agents = inbox.agents,
                            grouping = InboxGrouping.STATUS,
                            showArchived = false,
                            idleExpanded = idleExpanded,
                            onToggleIdle = { idleExpanded = !idleExpanded },
                            onOpen = { openAgent(model, context, it) },
                            onApprove = { inbox.approve(it.id) },
                            onDeny = { inbox.deny(it.id) },
                            onReply = { replyTo = it },
                            onTerminal = { openAgentTerminal(model, context, it) },
                        )
                        inboxNotes(inbox)
                    } else {
                        if (searching) {
                            item(key = "spaces-search") {
                                FilledField(
                                    value = filter.query,
                                    onValueChange = { filter = filter.copy(query = it) },
                                    placeholder = "Agents, hosts, spaces",
                                    leading = Icons.Outlined.Search,
                                    shape = MottyShapes.pill,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                )
                            }
                        }
                        item(key = "spaces-filter") {
                            SpacesFilterBar(
                                hosts = hosts,
                                hookedHosts = model.hosts.size,
                                filter = filter,
                                onFilter = { filter = it },
                                onHook = { model.nav.push(Route.Hosts) },
                                onSearch = {
                                    searching = !searching
                                    if (!searching) filter = filter.copy(query = "")
                                },
                            )
                        }
                        if (model.hosts.isEmpty()) {
                            item(key = "spaces-first-host") { FirstHostCard(onAdd = { model.nav.sheet = Sheet.NewHost }) }
                        }
                        spacesItems(
                            hosts = hosts,
                            workspaces = inbox.workspaces,
                            agentsIn = inbox::agentsIn,
                            live = live,
                            filter = filter,
                            inactiveOpen = inactiveOpen,
                            onToggleInactive = { host -> inactiveOpen = if (host in inactiveOpen) inactiveOpen - host else inactiveOpen + host },
                            actions = actions,
                        )
                    }
                }
            }
        }
        if (AppSettings.chiefButton.value) {
            AccentFab(
                Icons.AutoMirrored.Outlined.Chat,
                "Chief",
                onClick = { if (Features.agents.chief != null) model.nav.push(Route.Chief) else model.nav.sheet = Sheet.ChiefSetup },
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp).testTag("home-chief"),
            )
        }
    }
    replyTo?.let { agent -> ReplyDialog(agent, onDismiss = { replyTo = null }) }
}

/** Shown until the first host is saved. */
@Composable
private fun FirstHostCard(onAdd: () -> Unit) {
    CardGroup(Modifier.padding(vertical = 8.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Connect a computer", style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text)
            Footnote("Add a host to open its terminal and tmux sessions here. With motty-host on it, its agents show up too.")
            PrimaryButton("Add host", onAdd, Modifier.testTag("home-add"))
        }
    }
}

/**
 * Terminal-focused Home: the open terminal as a card, then every saved host; a tap connects.
 * The inbox is one tap away in the header.
 */
@Composable
private fun TerminalHome(model: MottyViewModel) {
    val agents = Features.inbox(LocalContext.current)
    Box(Modifier.fillMaxSize().background(MottyColors.background).statusBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            HomeHeader(model) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (AppSettings.headerInbox.value) {
                        HeaderIconButton(Icons.Outlined.Inbox, "Inbox", { model.nav.push(Route.Inbox) }, Modifier.testTag("home-Inbox"))
                    }
                    if (agents.needsYouCount > 0) {
                        Text(agents.needsYouCount.toString(), style = MottyType.sectionLabel, color = MottyColors.attention)
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 128.dp)) {
                if (model.session != null) {
                    item { SectionLabel("Sessions") }
                    item { LiveSessionCard(model) }
                }
                item { SectionLabel("Hosts") }
                if (model.hosts.isEmpty()) {
                    item { FirstHostCard(onAdd = { model.nav.sheet = Sheet.NewHost }) }
                }
                items(model.hosts, key = { it.id }) { host ->
                    CardGroup(Modifier.padding(vertical = 4.dp)) {
                        HostRow(host, model.hostActions, onClick = { model.connect(host) }, modifier = Modifier.testTag("host-${host.label}"))
                    }
                }
            }
        }
        AccentFab(
            Icons.Outlined.Add,
            "Add host",
            onClick = { model.nav.sheet = Sheet.NewHost },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp).testTag("home-add-host"),
        )
    }
}

/** The open terminal as a small preview card: tap to return, long-press for Close. */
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
                    .clip(MottyShapes.card)
                    .background(MottyColors.terminal)
                    .padding(10.dp),
            ) {
                Column {
                    MetaText("${host.username}@${host.hostname}")
                    MetaText("$ ▍", color = MottyColors.text)
                }
                Text(
                    host.transport(),
                    style = MottyType.meta,
                    color = MottyColors.onTransport,
                    modifier = Modifier.align(Alignment.TopEnd).clip(MottyShapes.pill).background(MottyColors.transport).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(host.label, style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text)
                Spacer(Modifier.width(6.dp))
                StatusDot(if (model.linkState == LinkState.CONNECTED) MottyColors.ok else MottyColors.attention)
            }
            MetaText(model.sessionTarget?.label ?: "shell")
        }
        PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
            PopoverItem("Open", { menu = false; model.nav.bringToFront(Route.Terminal) }, Icons.Outlined.Terminal)
            PopoverGap()
            PopoverItem("Close session", { menu = false; model.disconnect() }, Icons.Filled.Close, destructive = true)
        }
    }
}
