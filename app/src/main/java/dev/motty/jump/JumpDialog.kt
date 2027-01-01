package dev.motty.jump

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.motty.MottyViewModel
import dev.motty.features.Features
import dev.motty.features.agents.Workspace
import dev.motty.nav.Route
import dev.motty.ui.agents.AgentAvatar
import dev.motty.ui.agents.AgentStateIndicator
import dev.motty.ui.agents.NameLine
import dev.motty.ui.agents.sessionIcon
import dev.motty.ui.agents.spacesHosts
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.previewToast
import dev.motty.ui.home.liveSpace
import dev.motty.ui.home.openAgent
import dev.motty.ui.home.openSession
import dev.motty.ui.home.target
import dev.motty.session.SessionTarget

/**
 * Opens the jump dialog from wherever the app is: set by the app, read by the top bars. Null
 * where there is no dialog (a screen composed on its own), so its bar shows no button.
 */
val LocalJumpToSession = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * The jump dialog: every machine with its tmux and herdr sessions, workspaces, tabs and agents as
 * one tree over the whole app. One search field filters all of it (names, kinds such as
 * `terminal`, `tmux` or `herdr`, and agents such as `claude`); a tap on a row opens that target
 * the way Spaces and the sidebar do.
 */
@Composable
fun JumpDialog(model: MottyViewModel) {
    val context = LocalContext.current
    val inbox = Features.inbox(context)
    var query by rememberSaveable { mutableStateOf("") }
    val close = { model.nav.jumpOpen = false }
    BackHandler(onBack = close)
    val tree = buildJumpTree(
        hosts = spacesHosts(model.hosts.map { it.label }, inbox.workspaces),
        workspaces = inbox.workspaces,
        agentsIn = { inbox.agentsIn(it) },
        live = model.liveSpace(),
    )
    val rows = remember(tree, query) { tree.matching(query) }
    val searchField = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        searchField.requestFocus()
        keyboard?.show()
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(MottyColors.background)
            // Touches beside the rows must not reach the screen below.
            .pointerInput(Unit) { detectTapGestures { } }
            .safeDrawingPadding()
            .testTag("jump-dialog"),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Jump to a session, tab or agent",
                leading = Icons.Outlined.Search,
                shape = MottyShapes.pill,
                modifier = Modifier.weight(1f).focusRequester(searchField).testTag("jump-field"),
            )
            HeaderIconButton(Icons.Filled.Close, "Close", close, Modifier.testTag("jump-close"))
        }
        if (rows.isEmpty()) {
            MetaText(
                if (query.isBlank()) "No machines yet. Add a host to see its sessions here." else "Nothing matches “${query.trim()}”.",
                Modifier.padding(horizontal = 20.dp, vertical = 16.dp).testTag("jump-empty"),
            )
        }
        LazyColumn(Modifier.fillMaxSize().testTag("jump-list")) {
            items(rows, key = { it.key }) { row ->
                JumpRowItem(row, onClick = {
                    close()
                    jumpTo(model, context, row)
                })
            }
        }
    }
}

/** Goes where [row] points, the way the same row does in Spaces and the sidebar. */
private fun jumpTo(model: MottyViewModel, context: Context, row: JumpRow) {
    fun terminal(target: SessionTarget, space: Workspace) {
        if (!openSession(model, context, space.host, target)) previewToast(context, "open ${space.name} in the terminal")
    }
    when (val target = row.target) {
        JumpTarget.OpenTerminal -> model.nav.bringToFront(Route.Terminal)
        is JumpTarget.Machine -> {
            val host = model.hosts.firstOrNull { it.label == target.host }
            when {
                host == null -> previewToast(context, "connect to ${target.host}")
                model.sessionHost?.id == host.id -> model.nav.bringToFront(Route.Terminal)
                else -> model.connect(host)
            }
        }
        is JumpTarget.Session -> terminal(target.space.target(), target.space)
        is JumpTarget.HerdrWorkspace -> terminal(SessionTarget.Herdr(target.space.name, workspace = target.workspaceId), target.space)
        is JumpTarget.HerdrTab -> terminal(SessionTarget.Herdr(target.space.name, tab = target.tabId), target.space)
        is JumpTarget.HerdrPane -> terminal(SessionTarget.Herdr(target.space.name, pane = target.paneId), target.space)
        is JumpTarget.HookedAgent -> openAgent(model, context, target.agent)
    }
}

/** A row as Spaces draws its machines and sessions: icon, name, the kind in grey monospace. */
@Composable
private fun JumpRowItem(row: JumpRow, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp + 18.dp * row.depth, end = 16.dp, top = 9.dp, bottom = 9.dp)
            .testTag("jump-row-${row.key}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            NameLine(
                name = row.name,
                kind = row.kind,
                kindTag = "jump-kind-${row.key}",
                nameWeight = if (row.type == JumpType.MACHINE || row.type == JumpType.SESSION) FontWeight.SemiBold else FontWeight.Normal,
            ) {
                RowIcon(row)
            }
            row.meta?.let { MetaText(it, Modifier.padding(start = 26.dp, top = 2.dp)) }
        }
        row.agentState?.let {
            Spacer(Modifier.width(8.dp))
            AgentStateIndicator(it)
        }
    }
}

@Composable
private fun RowIcon(row: JumpRow) {
    val size = Modifier.size(18.dp)
    when (row.type) {
        JumpType.MACHINE -> Icon(Icons.Outlined.Dns, contentDescription = null, tint = MottyColors.host(row.name), modifier = size)
        JumpType.SESSION -> Icon(sessionIcon(row.multiplexer), contentDescription = null, tint = MottyColors.textSecondary, modifier = size)
        JumpType.WORKSPACE -> Icon(Icons.Outlined.GridView, contentDescription = null, tint = if (row.focused) MottyColors.accent else MottyColors.textSecondary, modifier = size)
        JumpType.TERMINAL -> Icon(Icons.Outlined.Terminal, contentDescription = null, tint = MottyColors.textSecondary, modifier = size)
        JumpType.AGENT -> {
            val kind = row.agentKind
            if (kind != null) AgentAvatar(kind, size = 18.dp) else AgentAvatar(row.agentName.orEmpty(), size = 18.dp)
        }
    }
}
