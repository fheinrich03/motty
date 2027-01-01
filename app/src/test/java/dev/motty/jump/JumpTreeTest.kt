package dev.motty.jump

import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.HerdrPane
import dev.motty.features.agents.HerdrPlace
import dev.motty.features.agents.HerdrSpace
import dev.motty.features.agents.HerdrTab
import dev.motty.features.agents.LiveRef
import dev.motty.features.agents.Workspace
import dev.motty.ui.agents.LiveSpace
import dev.motty.ui.agents.SpacesHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The jump dialog's tree and its search, without the UI. */
class JumpTreeTest {
    private val herdrSession = Workspace(
        host = "lagoon",
        name = "work",
        branch = "",
        unpushed = 0,
        multiplexer = "herdr",
        shells = emptyList(),
        herdr = listOf(
            HerdrSpace(
                "w1",
                "api",
                focused = true,
                tabs = listOf(
                    HerdrTab("w1:t1", "server", active = true, panes = listOf(HerdrPane("w1:p1", "", true, null))),
                    HerdrTab("w1:t2", "review", active = false, panes = listOf(HerdrPane("w1:p2", "", false, "claude"))),
                ),
            ),
            HerdrSpace(
                "w2",
                "docs",
                focused = false,
                tabs = listOf(
                    HerdrTab("w2:t1", "shell", active = true, panes = listOf(HerdrPane("w2:p1", "", true, null))),
                    HerdrTab("w2:t2", "research", active = false, panes = listOf(HerdrPane("w2:p9", "", false, "claude"))),
                ),
            ),
        ),
    )
    private val tmuxSession = Workspace("lagoon", "notes", "main", 0, "tmux", shells = listOf("zsh"))
    private val otherHostSession = Workspace("kayak", "mail", "main", 0, "tmux", shells = emptyList())

    private val claude = agent("a1", AgentKind.CLAUDE, "Fix flaky test", "work", LiveRef("h1", "", "w1:t2", "w1:p2", null, null, herdr = HerdrPlace("work", "w1", "w1:t2", "w1:p2")))
    private val codex = agent("a2", AgentKind.CODEX, "Port the parser", "notes", LiveRef("h1", "notes", "@1", "%1", null, null))
    private val agents = listOf(claude, codex)

    private val tree = buildJumpTree(
        hosts = listOf(SpacesHost("lagoon", listOf("tmux", "herdr"), real = true), SpacesHost("kayak", listOf("tmux"), real = true)),
        workspaces = listOf(herdrSession, tmuxSession, otherHostSession),
        agentsIn = { space -> agents.filter { it.host == space.host && it.project == space.name } },
        live = null,
    )

    private fun agent(id: String, kind: AgentKind, title: String, project: String, live: LiveRef) = Agent(
        id = id,
        kind = kind,
        title = title,
        detail = "",
        host = "lagoon",
        project = project,
        branch = "",
        model = "opus",
        context = 0,
        state = AgentState.WORKING,
        minutesAgo = 1,
        lastReply = "",
        live = live,
    )

    private fun List<JumpRow>.names() = map { it.name }

    @Test
    fun listsMachinesSessionsWorkspacesTabsAndAgentsDepthFirst() {
        assertEquals(
            listOf("lagoon", "work", "api", "server", "Fix flaky test", "docs", "shell", "Claude Code", "notes", "Port the parser", "zsh", "kayak", "mail"),
            tree.names(),
        )
        assertEquals(listOf(0, 1, 2, 3, 3, 2, 3, 3, 1, 2, 2, 0, 1), tree.map { it.depth })
        val byName = tree.associateBy { it.name }
        assertEquals("tmux · herdr", byName.getValue("lagoon").kind)
        assertEquals("herdr", byName.getValue("work").kind)
        assertEquals("workspace", byName.getValue("api").kind)
        assertEquals("terminal", byName.getValue("server").kind)
        assertEquals("Claude Code", byName.getValue("Fix flaky test").kind)
        assertTrue(byName.getValue("api").focused)
        // A tab that runs an agent is listed through its agent, not twice.
        assertTrue(tree.none { it.name == "review" || it.name == "research" })
    }

    @Test
    fun tmuxSessionListsItsAgentsAndShells() {
        val session = tree.indexOfFirst { it.name == "notes" }
        assertEquals(listOf("Port the parser", "zsh"), tree.drop(session + 1).take(2).names())
        assertEquals(listOf(2, 2), tree.drop(session + 1).take(2).map { it.depth })
    }

    @Test
    fun aBlankQueryKeepsEverything() {
        assertEquals(tree, tree.matching(""))
        assertEquals(tree, tree.matching("   "))
    }

    @Test
    fun agentNarrowsToItsSessionsKeepingTheAncestors() {
        val claudeRows = tree.matching("claude")
        assertEquals(listOf("lagoon", "work", "api", "Fix flaky test", "docs", "Claude Code"), claudeRows.names())
        assertTrue(claudeRows.none { it.name == "notes" || it.name == "Port the parser" || it.name == "kayak" })
        assertEquals(claudeRows, tree.matching("CLAUDE"))
    }

    @Test
    fun kindFindsTerminalsAndSessionKinds() {
        assertEquals(listOf("lagoon", "work", "api", "server", "docs", "shell", "notes", "zsh"), tree.matching("terminal").names())
        // The machine lists herdr among what it supports, so it stays.
        assertEquals(listOf("lagoon", "work"), tree.matching("herdr").names())
        assertEquals(listOf("lagoon", "notes", "kayak", "mail"), tree.matching("tmux").names())
    }

    @Test
    fun aMachineOrSessionNameKeepsEverythingBelowIt() {
        assertEquals(tree.filter { it.host == "kayak" }, tree.matching("kayak"))
        assertEquals(
            listOf("lagoon", "work", "api", "server", "Fix flaky test", "docs", "shell", "Claude Code"),
            tree.matching("work").names(),
        )
    }

    @Test
    fun everyWordMustMatch() {
        assertEquals(listOf("lagoon", "work", "docs", "Claude Code"), tree.matching("claude docs").names())
        assertEquals(emptyList<String>(), tree.matching("claude kayak").names())
        assertEquals(emptyList<String>(), tree.matching("nothing like it").names())
    }

    @Test
    fun agentsAreFoundByProjectModelAndTab() {
        assertEquals(listOf("lagoon", "work", "api", "Fix flaky test"), tree.matching("review").names())
        assertEquals(listOf("lagoon", "notes", "Port the parser"), tree.matching("parser").names())
    }

    @Test
    fun theOpenTerminalNotListedInSpacesGetsItsOwnRow() {
        val withLive = buildJumpTree(
            hosts = listOf(SpacesHost("lagoon", listOf("tmux"), real = true)),
            workspaces = emptyList(),
            agentsIn = { emptyList() },
            live = LiveSpace("lagoon", "shell", "SSH", connected = true, multiplexer = null),
        )
        assertEquals(listOf("lagoon", "shell"), withLive.names())
        assertEquals(JumpTarget.OpenTerminal, withLive[1].target)
        // A session that Spaces lists is not added a second time.
        val listed = buildJumpTree(
            hosts = listOf(SpacesHost("lagoon", listOf("tmux"), real = true)),
            workspaces = listOf(tmuxSession),
            agentsIn = { emptyList() },
            live = LiveSpace("lagoon", "notes", "SSH", connected = true, multiplexer = "tmux"),
        )
        assertEquals(1, listed.count { it.name == "notes" })
    }
}
