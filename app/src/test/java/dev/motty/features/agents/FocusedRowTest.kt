package dev.motty.features.agents

import dev.motty.ui.agents.FocusedRow
import dev.motty.ui.agents.WorkspaceAgent
import dev.motty.ui.agents.agents
import dev.motty.ui.agents.focusedRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Spaces frames one row: the one that stands for the pane herdr has focused. */
class FocusedRowTest {
    private fun pane(id: String, focused: Boolean = false, agent: String? = null) = HerdrPane(id, "", focused, agent)

    private fun hookedAgent(pane: String, tab: String) = Agent(
        id = "agent-$pane",
        kind = AgentKind.CLAUDE,
        title = "agent",
        detail = "",
        host = "lagoon",
        project = "work",
        branch = "",
        model = "opus",
        context = 0,
        state = AgentState.WORKING,
        minutesAgo = 1,
        lastReply = "",
        live = LiveRef("h1", "", tab, pane, null, null, herdr = HerdrPlace("work", "w1", tab, pane)),
    )

    private fun workspace(vararg tabs: HerdrTab) = HerdrSpace("w1", "firstmate", focused = true, tabs = tabs.toList())

    @Test
    fun aFocusedTerminalPaneFramesItsChip() {
        val space = workspace(
            HerdrTab("w1:t1", "shell", active = true, panes = listOf(pane("w1:p1", focused = true))),
            HerdrTab("w1:t2", "logs", active = false, panes = listOf(pane("w1:p2"))),
        )
        assertEquals(FocusedRow.Terminal("w1:t1"), space.focusedRow(emptyList(), space.agents(emptyList(), emptyList())))
    }

    @Test
    fun aFocusedAgentPaneFramesItsRowNotItsTab() {
        val agent = hookedAgent("w1:p2", "w1:t2")
        val space = workspace(
            HerdrTab("w1:t1", "shell", active = false, panes = listOf(pane("w1:p1"))),
            HerdrTab("w1:t2", "claude", active = true, panes = listOf(pane("w1:p2", focused = true))),
        )
        val listed = space.agents(listOf(agent), listOf(agent))
        assertEquals(FocusedRow.Agent("agent-w1:p2"), space.focusedRow(listOf(agent), listed))
    }

    @Test
    fun anAgentOnlyHerdrSeesIsFramedByItsPane() {
        val space = workspace(HerdrTab("w1:t1", "claude", active = true, panes = listOf(pane("w1:p1", focused = true, agent = "claude"))))
        val listed = space.agents(emptyList(), emptyList())
        assertEquals(FocusedRow.Agent("w1:p1"), space.focusedRow(emptyList(), listed))
    }

    @Test
    fun aFocusedShellNextToAnAgentFramesTheAgentOfItsTab() {
        val agent = hookedAgent("w1:p1", "w1:t1")
        val space = workspace(HerdrTab("w1:t1", "claude", active = true, panes = listOf(pane("w1:p1"), pane("w1:p2", focused = true))))
        assertEquals(FocusedRow.Agent("agent-w1:p1"), space.focusedRow(listOf(agent), space.agents(listOf(agent), listOf(agent))))
    }

    @Test
    fun withoutAgentsEveryTabIsAChip() {
        val agent = hookedAgent("w1:p1", "w1:t1")
        val space = workspace(HerdrTab("w1:t1", "claude", active = true, panes = listOf(pane("w1:p1", focused = true))))
        assertEquals(FocusedRow.Terminal("w1:t1"), space.focusedRow(listOf(agent), null))
    }

    @Test
    fun aWorkspaceWithoutTheFocusedPaneFramesNothing() {
        val space = workspace(HerdrTab("w1:t1", "shell", active = true, panes = listOf(pane("w1:p1"))))
        assertNull(space.focusedRow(emptyList(), emptyList<WorkspaceAgent>()))
    }

    @Test
    fun anAgentTheFilterHidesHasNoRowToFrame() {
        val agent = hookedAgent("w1:p1", "w1:t1")
        val space = workspace(HerdrTab("w1:t1", "claude", active = true, panes = listOf(pane("w1:p1", focused = true))))
        assertNull(space.focusedRow(listOf(agent), space.agents(listOf(agent), emptyList())))
    }
}
