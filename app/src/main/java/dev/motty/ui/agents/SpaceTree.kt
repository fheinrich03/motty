package dev.motty.ui.agents

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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

/** What a row in the sidebar stands for, shown as a small label next to its name. */
enum class NodeKind(val label: String, val icon: ImageVector) {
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

/** A small grey pill saying what a sidebar row is: "herdr session", "workspace", "open here". */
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

    /** The id of the pane it runs in. */
    val paneId: String?

    /** Whether it runs in [tab] of its workspace. */
    fun runsIn(tab: HerdrTab): Boolean

    data class Hooked(val agent: Agent, override val tab: String?) : WorkspaceAgent {
        override val key get() = agent.id
        override val paneId get() = agent.live?.herdr?.pane
        override fun runsIn(tab: HerdrTab) = agent.live?.herdr?.tab == tab.id
    }

    data class Seen(val pane: HerdrPane, val name: String, override val tab: String?) : WorkspaceAgent {
        override val key get() = pane.id
        override val paneId get() = pane.id
        override fun runsIn(tab: HerdrTab) = tab.panes.any { it.id == pane.id }
    }
}

/** The one row of a herdr workspace that stands for herdr's focused pane: a terminal tab's chip or an agent's row. */
sealed interface FocusedRow {
    data class Terminal(val tabId: String) : FocusedRow

    /** The agent row with this [WorkspaceAgent.key]. */
    data class Agent(val key: String) : FocusedRow
}

/**
 * The row standing for the pane herdr has focused (the one pane with the focus in the whole
 * session, so at most one workspace has it): its tab's chip when the tab is a terminal, else the
 * row of the agent in that pane, else an agent in the same tab. Null when the pane is not in this
 * workspace or has no row. [listed] are the agent rows shown; null when agents are hidden and
 * every tab is a chip.
 */
fun HerdrSpace.focusedRow(all: List<Agent>, listed: List<WorkspaceAgent>?): FocusedRow? {
    val tab = tabs.firstOrNull { tab -> tab.panes.any { it.focused } } ?: return null
    if (listed == null || !tab.hasAgent(all)) return FocusedRow.Terminal(tab.id)
    val paneId = tab.panes.first { it.focused }.id
    val entry = listed.firstOrNull { it.paneId == paneId } ?: listed.firstOrNull { it.runsIn(tab) }
    return entry?.let { FocusedRow.Agent(it.key) }
}

/** The width of the accent frame around herdr's focused pane in Spaces. */
internal val FocusFrameWidth = 1.5.dp

/** Frames a row in the accent color when it is herdr's focused pane, and marks it selected for accessibility and tests. */
internal fun Modifier.focusFrame(framed: Boolean, shape: Shape): Modifier =
    (if (framed) border(FocusFrameWidth, MottyColors.accent, shape) else this).semantics { selected = framed }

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
 * [tabs] of a herdr workspace as a horizontal row of chips, the active one light when
 * [highlightActive]. A tap opens the tab, a long-press its menu. Tags are `[tagPrefix]-[session]-[tab id]`.
 * With [markFocus] the chip of [focusedTabId] (the tab of herdr's focused pane) gets the accent frame
 * and is marked selected, the others not; [chipPadding] is the space left of a chip's icon.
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
    markFocus: Boolean = false,
    focusedTabId: String? = null,
    chipPadding: Dp = 12.dp,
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
                        framed = if (markFocus) tab.id == focusedTabId else null,
                        horizontalPadding = chipPadding,
                    )
                    if (menu != null) SpaceMenu(SpaceNode.herdrTab(space, tab, allAgents), expanded = tabMenu, onDismiss = { tabMenu = false }, actions = menu)
                }
                Spacer(Modifier.width(6.dp))
            }
        }
    }
}

/**
 * A herdr tab as a pill with the tab icon, white when it is its workspace's active tab. [framed]
 * non-null is Spaces' focus marking: true draws the accent frame, and either value sets the
 * selected semantics.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    framed: Boolean? = null,
    horizontalPadding: Dp = 12.dp,
) {
    val content = if (selected) MottyColors.background else MottyColors.text
    Row(
        modifier
            .height(34.dp)
            .clip(MottyShapes.pill)
            .background(if (selected) MottyColors.text else MottyColors.raised)
            .let { if (framed == null) it else it.focusFrame(framed, MottyShapes.pill) }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = horizontalPadding),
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
