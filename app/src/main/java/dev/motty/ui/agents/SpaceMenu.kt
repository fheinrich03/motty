package dev.motty.ui.agents

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.motty.agents.SpaceCommand
import dev.motty.agents.SpaceItem
import dev.motty.features.agents.Agent
import dev.motty.features.agents.HerdrPane
import dev.motty.features.agents.HerdrSpace
import dev.motty.features.agents.HerdrTab
import dev.motty.features.agents.Workspace
import dev.motty.session.SessionTarget
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyDialog
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.Text
import dev.motty.ui.design.toast

/**
 * A row the three-dot menu belongs to: a session card, a herdr workspace, tab or pane, or a tmux
 * pane. [agents] names the agents running in it, for the warning before it is closed.
 */
data class SpaceNode(
    val space: Workspace,
    val item: SpaceItem,
    val label: String,
    val agents: List<String>,
) {
    /** What "Open in terminal" attaches and focuses. */
    val target: SessionTarget
        get() = when (item) {
            is SpaceItem.HerdrWorkspace -> SessionTarget.Herdr(space.name, workspace = item.id)
            is SpaceItem.HerdrTab -> SessionTarget.Herdr(space.name, tab = item.id)
            is SpaceItem.HerdrPane -> SessionTarget.Herdr(space.name, pane = item.id)
            else -> item.session
        }

    /** "workspace", "tab", … as menu and dialog texts name it. */
    val kind: String
        get() = when (item) {
            is SpaceItem.TmuxSession, is SpaceItem.HerdrSession -> "session"
            is SpaceItem.HerdrWorkspace -> "workspace"
            is SpaceItem.HerdrTab -> "tab"
            is SpaceItem.TmuxPane, is SpaceItem.HerdrPane -> "pane"
        }

    companion object {
        /** A tmux or herdr session card, with every agent in it. */
        fun session(space: Workspace, agents: List<Agent>): SpaceNode {
            val item = if (space.multiplexer == "herdr") SpaceItem.HerdrSession(space.name) else SpaceItem.TmuxSession(space.name)
            val panes = space.herdr.flatMap { it.tabs }.flatMap { it.panes }
            return SpaceNode(space, item, space.name, agentNames(panes, agents))
        }

        fun herdrWorkspace(space: Workspace, workspace: HerdrSpace, agents: List<Agent>): SpaceNode {
            val inWorkspace = agents.filter { it.live?.herdr?.workspace == workspace.id }
            return SpaceNode(space, SpaceItem.HerdrWorkspace(space.name, workspace.id), workspace.label, agentNames(workspace.tabs.flatMap { it.panes }, inWorkspace))
        }

        fun herdrTab(space: Workspace, tab: HerdrTab, agents: List<Agent>): SpaceNode {
            val inTab = agents.filter { agent -> tab.panes.any { it.id == agent.live?.herdr?.pane } }
            return SpaceNode(space, SpaceItem.HerdrTab(space.name, tab.id), tab.label, agentNames(tab.panes, inTab))
        }

        fun herdrPane(space: Workspace, pane: HerdrPane, agent: Agent?): SpaceNode =
            SpaceNode(space, SpaceItem.HerdrPane(space.name, pane.id), pane.label.ifEmpty { agent?.title ?: pane.agent ?: pane.id }, agentNames(listOf(pane), listOfNotNull(agent)))

        /** One name per pane: the hook's agent, else the agent herdr itself sees in the pane. */
        private fun agentNames(panes: List<HerdrPane>, agents: List<Agent>): List<String> {
            val hooked = agents.mapNotNull { it.live?.herdr?.pane }.toSet()
            val seenByHerdr = panes.filter { it.id !in hooked }.mapNotNull { pane -> pane.agent?.let { agentKindOf(it)?.label ?: it } }
            return agents.map { it.kind.label } + seenByHerdr
        }
    }
}

/** What the menu does beyond copying: open the node, run a command on its host, start an agent in a session. */
class SpaceMenuActions(
    val open: (SpaceNode) -> Unit,
    val run: (SpaceNode, SpaceCommand) -> Unit,
    val newAgent: ((Workspace) -> Unit)? = null,
)

/** The three-dot button that opens a row's [SpaceMenu]. */
@Composable
fun SpaceMenuButton(node: SpaceNode, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Box(modifier.size(size).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.MoreVert, contentDescription = "More for ${node.label}", tint = MottyColors.textSecondary, modifier = Modifier.size(20.dp))
    }
}

/**
 * The menu of a session, workspace, tab or pane: open, create, rename, copy, and close or kill
 * after a confirmation that names the target and warns about agents running there.
 */
@Composable
fun SpaceMenu(node: SpaceNode, expanded: Boolean, onDismiss: () -> Unit, actions: SpaceMenuActions) {
    val context = LocalContext.current
    var confirming by remember { mutableStateOf<SpaceCommand?>(null) }
    var renaming by remember { mutableStateOf(false) }
    val item = node.item
    fun pick(action: () -> Unit) {
        onDismiss()
        action()
    }
    PopoverMenu(expanded = expanded, onDismissRequest = onDismiss) {
        PopoverItem("Open in terminal", { pick { actions.open(node) } }, Icons.Outlined.Terminal)
        val newLabel = when (item) {
            is SpaceItem.TmuxSession -> "New window"
            is SpaceItem.HerdrSession -> "New workspace"
            is SpaceItem.HerdrWorkspace -> "New tab"
            else -> null
        }
        if (newLabel != null) PopoverItem(newLabel, { pick { actions.run(node, SpaceCommand.New(item)) } }, Icons.Outlined.Add)
        val newAgent = actions.newAgent
        if (newAgent != null && node.kind == "session") PopoverItem("Agent…", { pick { newAgent(node.space) } }, Icons.Outlined.AutoAwesome, inactive = true)
        if (item !is SpaceItem.HerdrSession && item !is SpaceItem.TmuxPane) {
            PopoverItem("Rename…", { pick { renaming = true } }, Icons.Outlined.Edit)
        }
        PopoverItem("Copy name", {
            pick {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("name", node.label))
                toast(context, "Copied ${node.label}")
            }
        }, Icons.Outlined.ContentCopy)
        PopoverGap()
        val destroy = if (item is SpaceItem.TmuxSession || item is SpaceItem.HerdrSession) SpaceCommand.Kill(item) else SpaceCommand.Close(item)
        val destroyLabel = if (destroy is SpaceCommand.Kill) "Kill session" else "Close ${node.kind}"
        PopoverItem(destroyLabel, { pick { confirming = destroy } }, Icons.Filled.Close, destructive = true)
    }
    confirming?.let { command ->
        ConfirmDestroy(node, command, onDismiss = { confirming = null }, onConfirm = {
            confirming = null
            actions.run(node, command)
        })
    }
    if (renaming) {
        RenameDialog(node, onDismiss = { renaming = false }, onRename = { name ->
            renaming = false
            actions.run(node, SpaceCommand.Rename(item, name))
        })
    }
}

/** "Close workspace "api"?" with what ends, and a warning if agents run there. */
@Composable
fun ConfirmDestroy(node: SpaceNode, command: SpaceCommand, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val kill = command is SpaceCommand.Kill
    val where = "${node.space.multiplexer} session ${node.space.name} on ${node.space.host}"
    val what = when {
        kill && node.item is SpaceItem.HerdrSession -> "Stops $where and every pane in it. herdr keeps it in its list as stopped."
        kill -> "Ends $where and everything running in it."
        else -> "In $where. Whatever runs in it ends."
    }
    MottyDialog(
        title = if (kill) "Kill session \u201c${node.label}\u201d?" else "Close ${node.kind} \u201c${node.label}\u201d?",
        onDismissRequest = onDismiss,
        confirm = DialogAction(if (kill) "Kill" else "Close", destructive = true, onClick = onConfirm),
        dismiss = DialogAction("Cancel", onClick = onDismiss),
        modifier = Modifier.testTag("space-confirm"),
    ) {
        DialogText(what)
        if (node.agents.isNotEmpty()) {
            val names = node.agents.distinct().joinToString(", ")
            val running = if (node.agents.size == 1) "$names is running there" else "${node.agents.size} agents are running there ($names)"
            Text("$running and will be stopped.", style = MottyType.rowSubtitle, color = MottyColors.attention, modifier = Modifier.testTag("space-confirm-agents"))
        }
    }
}

@Composable
private fun RenameDialog(node: SpaceNode, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by remember { mutableStateOf(node.label) }
    MottyDialog(
        title = "Rename ${node.kind}",
        onDismissRequest = onDismiss,
        confirm = DialogAction("Rename", onClick = { if (name.isNotBlank() && name != node.label) onRename(name.trim()) else onDismiss() }),
        dismiss = DialogAction("Cancel", onClick = onDismiss),
        modifier = Modifier.testTag("space-rename"),
    ) {
        FilledField(value = name, onValueChange = { name = it }, placeholder = node.label, container = MottyColors.high, modifier = Modifier.testTag("space-rename-field"))
    }
}
