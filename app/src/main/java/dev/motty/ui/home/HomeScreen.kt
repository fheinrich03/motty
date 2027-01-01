package dev.motty.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.motty.MottyViewModel
import dev.motty.data.HomeView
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
import dev.motty.features.agents.isSubagent
import dev.motty.features.agents.needsYouCount
import dev.motty.features.chat.ChatTarget
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.session.SessionTarget
import dev.motty.ui.agents.InboxFilter
import dev.motty.ui.agents.InboxFilterChips
import dev.motty.ui.agents.InboxGrouping
import dev.motty.ui.agents.LiveSpace
import dev.motty.ui.agents.ReplyDialog
import dev.motty.ui.agents.SpacesActions
import dev.motty.ui.agents.SpacesFilter
import dev.motty.ui.agents.SpacesFilterBar
import dev.motty.ui.agents.inboxItems
import dev.motty.ui.agents.inboxNotes
import dev.motty.push.AgentNotifier
import dev.motty.ui.design.Refreshable
import dev.motty.ui.agents.spacesHosts
import dev.motty.ui.agents.spacesItems
import dev.motty.ui.design.AccentFab
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PrimaryButton
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.StatusDot
import dev.motty.ui.design.previewToast
import dev.motty.data.AppSettings
import dev.motty.ui.settings.transport

/** Home: Inbox, Spaces or Terminals, as the switch at its top left says. */
@Composable
fun HomeScreen(model: MottyViewModel) {
    val view = LocalView.current
    val keepScreenOn = AppSettings.keepScreenOn.value
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    Home(model)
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

/** Opens the terminal (not Chat View) at a real agent's tmux or herdr session, with its pane selected first. */
fun openAgentTerminal(model: MottyViewModel, context: Context, agent: Agent) {
    val live = agent.live ?: return
    model.nav.sheet = null
    val herdr = live.herdr
    model.showTerminal(live.hostId, if (herdr != null) SessionTarget.Herdr(herdr.session) else SessionTarget.Tmux(live.tmuxSession))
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
 * named [hostLabel], in the terminal: a tap on a session, workspace or tab asks for its terminal,
 * so Chat View does not cover it. herdr is focused over SSH first, which also switches a terminal
 * that shows the session already (the link alone would only show it); then the link attaches or
 * shows it.
 */
fun openSession(model: MottyViewModel, context: Context, hostLabel: String, target: SessionTarget): Boolean {
    val host = model.hosts.firstOrNull { it.label == hostLabel } ?: return false
    model.nav.sheet = null
    model.showTerminal(host.id, target)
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

/** The open terminal as Spaces and the jump dialog show it, or null without one. */
fun MottyViewModel.liveSpace(): LiveSpace? = sessionHost?.let { host ->
    val target = sessionTarget
    LiveSpace(host.label, target?.name ?: "shell", host.transport(), connected, target?.multiplexer)
}

/** The session a Spaces card or sidebar node stands for. */
fun Workspace.target(): SessionTarget = if (multiplexer == "herdr") SessionTarget.Herdr(name) else SessionTarget.Tmux(name)

/**
 * The header: the view switch (Inbox · Spaces · Terminals) with the chosen view's name on the
 * left, devices, web servers and settings on the right.
 */
@Composable
private fun HomeHeader(model: MottyViewModel, needsYou: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val views = HomeView.entries
        SegmentPill(
            views.map { Segment(it.label, it.icon(), tag = "home-${it.label}") },
            selected = views.indexOf(model.homeView),
            onSelect = { model.homeView = views[it] },
        )
        // Weighted, so on a narrow phone the title gives way before the header buttons do.
        Row(Modifier.weight(1f).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                model.homeView.label,
                style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = MottyColors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).testTag("home-view-title"),
            )
            if (needsYou) StatusDot(MottyColors.attention, Modifier.padding(start = 8.dp).testTag("home-needs-you"))
        }
        HeaderIconButton(Icons.Outlined.Search, "Jump to…", { model.nav.jumpOpen = true }, Modifier.testTag("home-jump"))
        if (AppSettings.headerDevices.value) HeaderIconButton(Icons.Outlined.PhoneAndroid, "Devices", { model.nav.sheet = Sheet.Devices })
        if (AppSettings.headerWebServers.value) HeaderIconButton(Icons.Outlined.Language, "Web servers", { model.nav.sheet = Sheet.WebServers })
        HeaderIconButton(Icons.Outlined.Settings, "Settings", { model.nav.push(Route.Settings) })
    }
}

private fun HomeView.icon() = when (this) {
    HomeView.INBOX -> Icons.Outlined.Inbox
    HomeView.SPACES -> Icons.Outlined.GridView
    HomeView.TERMINALS -> Icons.Outlined.Terminal
}

/**
 * Home. Inbox: only agents, by state. Spaces: each host with its tmux and herdr sessions, their
 * workspaces, terminal tabs and agents. Terminals: the same without agents, and a button for a new
 * host. The open terminal shows up on its host's session.
 */
@Composable
private fun Home(model: MottyViewModel) {
    val context = LocalContext.current
    val inbox = Features.inbox(context)
    val view = model.homeView
    var idleExpanded by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var filter by remember { mutableStateOf(SpacesFilter()) }
    var inactiveOpen by remember { mutableStateOf(setOf<String>()) }
    // Folding state of machines, sessions and workspaces: the keys that differ from their default.
    var toggled by rememberSaveable(stateSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })) { mutableStateOf(setOf<String>()) }
    var replyTo by remember { mutableStateOf<Agent?>(null) }
    var inboxFilter by rememberSaveable(stateSaver = InboxFilter.Saver) { mutableStateOf(InboxFilter()) }
    // Spaces groups by host label, so two saved hosts with the same label share one section.
    val hosts = spacesHosts(model.hosts.map { it.label }, inbox.workspaces)
    val live = model.liveSpace()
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
            HomeHeader(model, needsYou = inbox.needsYouCount > 0)
            Refreshable(
                refreshing = (inbox as? LiveAgentSource)?.refreshing == true,
                onRefresh = { (inbox as? LiveAgentSource)?.pullToRefresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(Modifier.fillMaxSize().testTag("home-list"), contentPadding = PaddingValues(bottom = 128.dp)) {
                    if (view == HomeView.INBOX) {
                        if (inbox.agents.isNotEmpty()) {
                            item(key = "inbox-filter") {
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    InboxFilterChips(inboxFilter, { inboxFilter = it })
                                }
                            }
                        }
                        inboxItems(
                            agents = inbox.agents.filter { inboxFilter.allows(it, inbox.isSubagent(it)) },
                            subagent = { inbox.isSubagent(it) },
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
                                    placeholder = if (view == HomeView.SPACES) "Agents, hosts, sessions" else "Hosts, sessions",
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
                            toggled = toggled,
                            onToggle = { key -> toggled = if (key in toggled) toggled - key else toggled + key },
                            actions = actions,
                            showAgents = view == HomeView.SPACES,
                        )
                    }
                }
            }
        }
        val fabModifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp)
        if (view == HomeView.TERMINALS) {
            AccentFab(Icons.Outlined.Add, "Add host", onClick = { model.nav.sheet = Sheet.NewHost }, modifier = fabModifier.testTag("home-add-host"))
        } else if (AppSettings.chiefButton.value) {
            AccentFab(
                Icons.AutoMirrored.Outlined.Chat,
                "Chief",
                onClick = { if (Features.agents.chief != null) model.nav.push(Route.Chief) else model.nav.sheet = Sheet.ChiefSetup },
                modifier = fabModifier.testTag("home-chief"),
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
