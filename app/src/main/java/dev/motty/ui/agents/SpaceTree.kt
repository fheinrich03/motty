package dev.motty.ui.agents

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.motty.features.agents.Agent
import dev.motty.features.agents.HerdrPane
import dev.motty.features.agents.HerdrSpace
import dev.motty.features.agents.HerdrTab
import dev.motty.features.agents.Workspace
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.Text

/** What a row in Spaces or the sidebar stands for, shown as a small label next to its name. */
enum class NodeKind(val label: String, val icon: ImageVector) {
    HOST("host", Icons.Outlined.Dns),
    HERDR("herdr session", Icons.Outlined.ViewColumn),
    TMUX("tmux session", Icons.Outlined.ViewColumn),
    SHELL("shell", Icons.Outlined.Terminal),
    WORKSPACE("workspace", Icons.Outlined.GridView),
    TAB("tab", Icons.Outlined.Tab),
    AGENT("agent", Icons.Outlined.SmartToy),
    OPEN("open here", Icons.Outlined.PhoneAndroid),
    ;

    companion object {
        fun session(multiplexer: String) = if (multiplexer == "herdr") HERDR else TMUX
    }
}

/** A small grey pill saying what a row is: "host", "herdr session", "workspace", "open here". */
@Composable
fun KindLabel(kind: NodeKind, modifier: Modifier = Modifier, highlighted: Boolean = false) {
    val color = if (highlighted) MottyColors.accent else MottyColors.textSecondary
    Row(
        modifier
            .clip(MottyShapes.pill)
            .background(if (highlighted) MottyColors.accentContainer else MottyColors.raised)
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .testTag("kind-${kind.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(kind.icon, contentDescription = null, tint = color, modifier = Modifier.size(11.dp))
        Spacer(Modifier.width(3.dp))
        Text(kind.label, fontSize = 11.sp, color = color, maxLines = 1)
    }
}

/** An agent under a herdr workspace: one a motty-host hook reports, or one only herdr sees in a pane. */
sealed interface WorkspaceAgent {
    val key: String

    /** The name of the tab it runs in, when the workspace has more than one tab or the tab is named. */
    val tab: String?

    data class Hooked(val agent: Agent, override val tab: String?) : WorkspaceAgent {
        override val key get() = agent.id
    }

    data class Seen(val pane: HerdrPane, val name: String, override val tab: String?) : WorkspaceAgent {
        override val key get() = pane.id
    }
}

/** Whether a tab runs an agent, hooked or seen by herdr; the others are plain terminals. */
fun HerdrTab.hasAgent(agents: List<Agent>): Boolean =
    panes.any { pane -> pane.agent != null || agents.any { it.live?.herdr?.pane == pane.id } }

/** The tabs of [workspace] without an agent: the terminals, shown as a row of chips. */
fun HerdrSpace.terminalTabs(agents: List<Agent>): List<HerdrTab> = tabs.filterNot { it.hasAgent(agents) }

/**
 * Every agent in [workspace]: the hooked ones among [shown] (the filter's pick of [all]), then
 * panes where only herdr sees an agent. [all] decides which panes count as hooked.
 */
fun HerdrSpace.agents(all: List<Agent>, shown: List<Agent>): List<WorkspaceAgent> {
    fun tabLabel(tab: HerdrTab?): String? = tab?.let { found -> found.label.takeIf { tabs.size > 1 || it != found.id } }
    val hooked = shown.filter { it.live?.herdr?.workspace == id }.map { agent ->
        WorkspaceAgent.Hooked(agent, tabLabel(tabs.firstOrNull { it.id == agent.live?.herdr?.tab }))
    }
    val hookedPanes = all.mapNotNull { it.live?.herdr?.pane }.toSet()
    val seen = tabs.flatMap { tab ->
        tab.panes.filter { it.agent != null && it.id !in hookedPanes }.map { pane ->
            WorkspaceAgent.Seen(pane, pane.agent.orEmpty(), tabLabel(tab))
        }
    }
    return hooked + seen
}

/**
 * [tabs] of a herdr workspace as a horizontal row of chips, the active one light. A tap opens the
 * tab, a long-press its menu. Tags are `[tagPrefix]-[session]-[tab id]`.
 */
@Composable
fun TerminalChips(
    space: Workspace,
    tabs: List<HerdrTab>,
    allAgents: List<Agent>,
    highlightActive: Boolean,
    onOpen: (HerdrTab) -> Unit,
    menu: SpaceMenuActions?,
    tagPrefix: String,
    modifier: Modifier = Modifier,
    start: Dp = 34.dp,
) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = start, end = 18.dp, bottom = 4.dp)) {
        for (tab in tabs) {
            key(tab.id) {
                var tabMenu by remember { mutableStateOf(false) }
                Box {
                    TabChip(
                        tab.label,
                        selected = highlightActive && tab.active,
                        onClick = { onOpen(tab) },
                        onLongClick = { if (menu != null) tabMenu = true },
                        modifier = Modifier.testTag("$tagPrefix-${space.name}-${tab.id}"),
                    )
                    if (menu != null) SpaceMenu(SpaceNode.herdrTab(space, tab, allAgents), expanded = tabMenu, onDismiss = { tabMenu = false }, actions = menu)
                }
                Spacer(Modifier.width(6.dp))
            }
        }
    }
}

/** A herdr tab as a pill with the tab icon, white when it is its workspace's active tab. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val content = if (selected) MottyColors.background else MottyColors.text
    Row(
        modifier
            .height(34.dp)
            .clip(MottyShapes.pill)
            .background(if (selected) MottyColors.text else MottyColors.raised)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Terminal, contentDescription = "Terminal tab", tint = if (selected) content else MottyColors.textSecondary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = content, maxLines = 1)
    }
}

/** The thin caption above a workspace's terminals or agents. */
@Composable
fun TreeCaption(text: String, modifier: Modifier = Modifier, start: Dp = 34.dp) {
    Text(
        text,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = MottyColors.textTertiary,
        modifier = modifier.padding(start = start, top = 4.dp, bottom = 3.dp),
    )
}

/** Background for a focused or plain row. */
fun highlight(on: Boolean): Color = if (on) MottyColors.accentContainer else Color.Transparent
