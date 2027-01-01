package dev.motty.features.agents

import dev.motty.ui.agents.AgentLevel
import dev.motty.ui.agents.InboxFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A worker's workspace is marked by a leading "└" in its label; its agents are subagents, and the inbox filters by kind and level. */
class WorkerWorkspaceTest {
    private fun space(id: String, label: String) = HerdrSpace(id, label, focused = false, tabs = emptyList())

    private val session = Workspace(
        host = "lagoon",
        name = "work",
        branch = "",
        unpushed = 0,
        multiplexer = "herdr",
        shells = emptyList(),
        herdr = listOf(space("w1", "firstmate"), space("w2", "└ MT-36-spaces-layout · p:R08Djo06xDUJJwYBFjn4UQ")),
    )

    private fun agent(id: String, kind: AgentKind, workspace: String?) = Agent(
        id = id,
        kind = kind,
        title = id,
        detail = "",
        host = "lagoon",
        project = "work",
        branch = "",
        model = "opus",
        context = 0,
        state = AgentState.WORKING,
        minutesAgo = 1,
        lastReply = "",
        live = LiveRef("h1", "", "t", "p", null, null, herdr = workspace?.let { HerdrPlace("work", it, "$it:t1", "$it:p1") }),
    )

    @Test
    fun theMarkMakesAWorkspaceAWorkerAndLeavesTheNameWithoutIt() {
        val worker = space("w2", "└ MT-36-spaces-layout · p:abc")
        assertTrue(worker.isWorker)
        assertEquals("MT-36-spaces-layout · p:abc", worker.displayName)
        assertEquals("└ MT-36-spaces-layout · p:abc", worker.label)
        assertTrue(space("w3", "  └ padded").isWorker)
        assertEquals("padded", space("w3", "  └ padded").displayName)
    }

    @Test
    fun anOrdinaryWorkspaceIsNoWorker() {
        val plain = space("w1", "firstmate")
        assertFalse(plain.isWorker)
        assertEquals("firstmate", plain.displayName)
        assertFalse(space("w4", "a └ in the middle").isWorker)
    }

    @Test
    fun anAgentInAWorkersWorkspaceIsASubagent() {
        val all = listOf(session)
        assertTrue(agent("sub", AgentKind.CLAUDE, "w2").runsInWorkerWorkspace(all))
        assertFalse(agent("main", AgentKind.CLAUDE, "w1").runsInWorkerWorkspace(all))
        assertFalse("a tmux agent or a sample has no herdr place", agent("tmux", AgentKind.CLAUDE, null).runsInWorkerWorkspace(all))
        assertFalse("another host's workspace id is not ours", agent("other", AgentKind.CLAUDE, "w2").copy(host = "kayak").runsInWorkerWorkspace(all))
    }

    @Test
    fun theFilterNarrowsByKindAndLevelTogether() {
        val claudeMain = agent("a", AgentKind.CLAUDE, "w1")
        val claudeSub = agent("b", AgentKind.CLAUDE, "w2")
        val codexSub = agent("c", AgentKind.CODEX, "w2")
        fun shown(filter: InboxFilter) = listOf(claudeMain to false, claudeSub to true, codexSub to true)
            .filter { (agent, sub) -> filter.allows(agent, sub) }
            .map { it.first.id }

        assertEquals(listOf("a", "b", "c"), shown(InboxFilter()))
        assertEquals(listOf("a", "b"), shown(InboxFilter(kind = AgentKind.CLAUDE)))
        assertEquals(listOf("a"), shown(InboxFilter(level = AgentLevel.MAIN)))
        assertEquals(listOf("b", "c"), shown(InboxFilter(level = AgentLevel.SUB)))
        assertEquals(listOf("c"), shown(InboxFilter(kind = AgentKind.CODEX, level = AgentLevel.SUB)))
        assertEquals(emptyList<String>(), shown(InboxFilter(kind = AgentKind.CODEX, level = AgentLevel.MAIN)))
        assertFalse(InboxFilter().active)
        assertTrue(InboxFilter(level = AgentLevel.SUB).active)
    }
}
