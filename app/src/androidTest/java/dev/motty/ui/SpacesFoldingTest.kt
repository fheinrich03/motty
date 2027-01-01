package dev.motty.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.MainActivity
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.HerdrPane
import dev.motty.features.agents.HerdrPlace
import dev.motty.features.agents.HerdrSpace
import dev.motty.features.agents.HerdrTab
import dev.motty.features.agents.LiveRef
import dev.motty.features.agents.Workspace
import dev.motty.ui.agents.SpaceMenuActions
import dev.motty.ui.agents.SpacesActions
import dev.motty.ui.agents.SpacesFilter
import dev.motty.ui.agents.SpacesHost
import dev.motty.ui.agents.spacesItems
import dev.motty.ui.agents.workspaceKey
import dev.motty.ui.design.MottyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Spaces folds like an accordion: a tap on a machine, session or workspace row opens or closes it,
 * a long-press opens the menu of a session or workspace, and only terminal tabs and agents open
 * something on a tap. A worker's workspace ("└ …") sits one step in and starts closed.
 */
@RunWith(AndroidJUnit4::class)
class SpacesFoldingTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val host = SpacesHost("lagoon", listOf("tmux", "herdr"), real = true)

    /** The herdr session with [focusedPane] as the one pane herdr has focused. */
    private fun herdrSession(focusedPane: String) = Workspace(
        host = "lagoon",
        name = "main",
        branch = "",
        unpushed = 0,
        multiplexer = "herdr",
        shells = emptyList(),
        herdr = listOf(
            HerdrSpace(
                "w1",
                "firstmate",
                focused = focusedPane.startsWith("w1"),
                tabs = listOf(HerdrTab("w1:t1", "shell", active = true, panes = listOf(HerdrPane("w1:p1", "", focusedPane == "w1:p1", null)))),
            ),
            HerdrSpace(
                "w2",
                "└ MT-36-spaces-layout · p:abc",
                focused = focusedPane.startsWith("w2"),
                tabs = listOf(
                    HerdrTab("w2:t1", "claude", active = true, panes = listOf(HerdrPane("w2:p1", "", focusedPane == "w2:p1", null))),
                    HerdrTab("w2:t2", "logs", active = false, panes = listOf(HerdrPane("w2:p2", "", focusedPane == "w2:p2", null))),
                ),
            ),
        ),
    )
    private val tmux = Workspace("lagoon", "notes", "main", 0, "tmux", shells = emptyList())

    private val workerAgent = agent("worker-agent", "Lay out Spaces", LiveRef("h1", "", "w2:t1", "w2:p1", null, null, herdr = HerdrPlace("main", "w2", "w2:t1", "w2:p1")))
    private val tmuxAgent = agent("tmux-agent", "Tidy notes", LiveRef("h1", "notes", "@1", "%1", null, null))

    private fun agent(id: String, title: String, live: LiveRef) = Agent(
        id = id, kind = AgentKind.CLAUDE, title = title, detail = "", host = "lagoon", project = "x", branch = "", model = "opus",
        context = 0, state = AgentState.WORKING, minutesAgo = 1, lastReply = "", live = live,
    )

    private val opened = mutableListOf<String>()
    private val menuActions = SpaceMenuActions(open = { opened += "menu-open:${it.label}" }, run = { _, _ -> })
    private val actions = SpacesActions(
        openAgent = { opened += "agent:${it.id}" },
        reply = {},
        newWorkspace = { _, _ -> },
        openLive = {},
        openSpace = { opened += "space:${it.name}" },
        openHerdr = { space, target -> opened += "herdr:${space.name}:$target" },
        closeLive = {},
        toolbarSettings = {},
        menu = menuActions,
    )

    /** [tall] lets the list compose every row, also those below a short emulator screen; for tests that only read the tree. */
    private fun show(focusedPane: String = "w1:p1", open: Set<String> = emptySet(), tall: Boolean = false) {
        val herdr = herdrSession(focusedPane)
        rule.runOnUiThread {
            rule.activity.setContent {
                MottyTheme {
                    var toggled by remember { mutableStateOf(open) }
                    LazyColumn(if (tall) Modifier.requiredHeight(3000.dp) else Modifier) {
                        spacesItems(
                            hosts = listOf(host),
                            workspaces = listOf(herdr, tmux),
                            agentsIn = { space ->
                                listOf(workerAgent, tmuxAgent).filter { agent ->
                                    val place = agent.live?.herdr
                                    if (space.multiplexer == "herdr") place?.session == space.name else place == null && agent.live?.tmuxSession == space.name
                                }
                            },
                            live = null,
                            filter = SpacesFilter(),
                            inactiveOpen = emptySet(),
                            onToggleInactive = {},
                            toggled = toggled,
                            onToggle = { key -> toggled = if (key in toggled) toggled - key else toggled + key },
                            actions = actions,
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertIsSelectedRow(expected: Boolean) =
        assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, expected))

    private fun exists(tag: String, unmerged: Boolean = false) = rule.onAllNodesWithTag(tag, useUnmergedTree = unmerged).fetchSemanticsNodes().isNotEmpty()

    private fun left(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.left

    private fun selectedRows() = rule.onAllNodes(isSelected(), useUnmergedTree = false).fetchSemanticsNodes().size

    private fun iconLeft(icon: SemanticsMatcher) = rule.onNode(icon, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left

    @Test
    fun aWorkersWorkspaceIsIndentedAndStartsClosed() {
        show()
        rule.onNodeWithTag("space-herdr-worker-main-w2", useUnmergedTree = true).assertIsDisplayed()
        rule.onAllNodesWithTag("space-herdr-worker-main-w1", useUnmergedTree = true).assertCountEquals(0)
        // The worker's frame and everything in it start right of the ordinary workspace's.
        assertTrue(left("space-herdr-workspace-main-w2") > left("space-herdr-workspace-main-w1"))
        // The app draws the mark itself: the name shows without the "└ " of herdr's label.
        rule.onNode(hasText("MT-36-spaces-layout · p:abc")).assertIsDisplayed()
        // Closed: no tabs and no agent row, but the header says an agent is in there.
        assertTrue(!exists("space-herdr-tab-main-w2:t2") && !exists("space-agent-worker-agent"))
        assertTrue(exists("space-herdr-workspace-agents-main-w2", unmerged = true))
        // The ordinary workspace is open.
        assertTrue(exists("space-herdr-tab-main-w1:t1"))

        rule.onNodeWithTag("space-herdr-workspace-main-w2").performClick()
        assertTrue(exists("space-herdr-tab-main-w2:t2"))
        assertTrue(exists("space-agent-worker-agent"))
        assertTrue(!exists("space-herdr-workspace-agents-main-w2", unmerged = true))
        // Its tabs sit right of the ordinary workspace's tabs.
        assertTrue(left("space-herdr-tab-main-w2:t2") > left("space-herdr-tab-main-w1:t1"))
        assertEquals("a tap on a header opens nothing", emptyList<String>(), opened)
    }

    @Test
    fun aTapFoldsAWorkspaceASessionAndAMachine() {
        show()
        rule.onNodeWithTag("space-herdr-workspace-main-w1").performClick()
        assertTrue(!exists("space-herdr-tab-main-w1:t1"))
        rule.onNodeWithTag("space-herdr-workspace-main-w1").performClick()
        assertTrue(exists("space-herdr-tab-main-w1:t1"))

        rule.onNodeWithTag("space-session-lagoon/herdr:main").performClick()
        assertTrue(!exists("space-herdr-workspace-main-w1") && !exists("space-herdr-workspace-main-w2"))
        assertTrue("the tmux card stays", exists("space-session-lagoon/notes"))
        rule.onNodeWithTag("space-session-lagoon/herdr:main").performClick()
        assertTrue(exists("space-herdr-workspace-main-w1"))

        rule.onNodeWithTag("space-host-lagoon").performClick()
        assertTrue(!exists("space-card-lagoon/herdr:main") && !exists("space-card-lagoon/notes"))
        assertTrue(exists("space-host-lagoon"))
        rule.onNodeWithTag("space-host-lagoon").performClick()
        assertTrue(exists("space-card-lagoon/notes"))
        assertEquals("folding opens nothing", emptyList<String>(), opened)
    }

    @Test
    fun aLongPressOpensTheMenuOfASessionAndAWorkspaceButNotOfAMachine() {
        show()
        rule.onNodeWithTag("space-herdr-workspace-main-w1").performTouchInput { longClick() }
        rule.onNodeWithText("Open in terminal").assertIsDisplayed()
        rule.onNodeWithText("Open in terminal").performClick()
        assertEquals(listOf("menu-open:firstmate"), opened)
        assertTrue("a long-press does not fold", exists("space-herdr-tab-main-w1:t1"))

        opened.clear()
        rule.onNodeWithTag("space-session-lagoon/notes").performTouchInput { longClick() }
        rule.onNodeWithText("Open in terminal").performClick()
        assertEquals(listOf("menu-open:notes"), opened)

        rule.onNodeWithTag("space-host-lagoon").performTouchInput { longClick() }
        rule.onAllNodesWithTag("space-host-lagoon").assertCountEquals(1)
        rule.onAllNodesWithText("Open in terminal").assertCountEquals(0)
    }

    @Test
    fun onlyTerminalTabsAndAgentsOpenSomethingOnATap() {
        show()
        rule.onNodeWithTag("space-herdr-tab-main-w1:t1").performClick()
        rule.onNodeWithTag("space-open-lagoon/notes").performClick()
        rule.onNodeWithTag("space-agent-tmux-agent").performClick()
        assertEquals(3, opened.size)
        assertTrue(opened[0].startsWith("herdr:main:"))
        assertEquals("space:notes", opened[1])
        assertEquals("agent:tmux-agent", opened[2])
    }

    @Test
    fun onlyTheRowOfHerdrsFocusedPaneIsFramed() {
        // A terminal pane has the focus: its chip is the one framed row, no workspace and no agent is.
        show(open = setOf(workspaceKey(herdrSession("w1:p1"), herdrSession("w1:p1").herdr[1])), tall = true)
        assertEquals(1, selectedRows())
        rule.onNodeWithTag("space-herdr-tab-main-w1:t1").assertIsSelectedRow(true)
        rule.onNodeWithTag("space-herdr-tab-main-w2:t2").assertIsSelectedRow(false)
        rule.onNodeWithTag("space-agent-worker-agent").assertIsSelectedRow(false)
        rule.onNodeWithTag("space-agent-tmux-agent").assertIsSelectedRow(false)
        // Headers carry no focus marking, whichever workspace holds the focus.
        rule.onNodeWithTag("space-herdr-workspace-main-w1").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        rule.onNodeWithTag("space-herdr-workspace-main-w2").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
    }

    @Test
    fun theFocusFrameMovesToTheAgentRowWhenHerdrFocusesItsPane() {
        show(focusedPane = "w2:p1", open = setOf(workspaceKey(herdrSession("w2:p1"), herdrSession("w2:p1").herdr[1])), tall = true)
        assertEquals(1, selectedRows())
        rule.onNodeWithTag("space-agent-worker-agent").assertIsSelectedRow(true)
        rule.onNodeWithTag("space-herdr-tab-main-w1:t1").assertIsSelectedRow(false)
        rule.onNodeWithTag("space-herdr-tab-main-w2:t2").assertIsSelectedRow(false)
        rule.onNodeWithTag("space-herdr-workspace-main-w2").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
    }

    @Test
    fun rowsInAWorkspaceShareTheIconLineOfItsHeader() {
        show(open = setOf(workspaceKey(herdrSession("w1:p1"), herdrSession("w1:p1").herdr[1])), tall = true)
        for (workspace in listOf("w1", "w2")) {
            val header = iconLeft(hasTestTag("space-herdr-workspace-icon-main-$workspace"))
            val chip = iconLeft(hasContentDescription("Terminal tab") and hasAnyAncestor(hasTestTag("space-herdr-tab-main-$workspace:t${if (workspace == "w1") 1 else 2}")))
            assertEquals("chip icon of $workspace", header, chip, 1f)
        }
        val header = iconLeft(hasTestTag("space-herdr-workspace-icon-main-w2"))
        val agent = iconLeft(hasTestTag("agent-icon-CLAUDE") and hasAnyAncestor(hasTestTag("space-agent-worker-agent")))
        assertEquals("agent icon", header, agent, 1f)
        // A session's agent and terminal chip sit on the session icon's line, with no step in.
        val session = left("space-session-lagoon/notes")
        val sessionAgent = iconLeft(hasTestTag("agent-icon-CLAUDE") and hasAnyAncestor(hasTestTag("space-agent-tmux-agent")))
        val sessionChip = iconLeft(hasContentDescription("Terminal tab") and hasAnyAncestor(hasTestTag("space-open-lagoon/notes")))
        assertEquals(sessionAgent, sessionChip, 1f)
        assertTrue(sessionAgent > session)
    }

    @Test
    fun theChevronsSitAtTheRightEnd() {
        show(tall = true)
        val host = rule.onNodeWithTag("space-host-lagoon").fetchSemanticsNode().boundsInRoot
        val hostChevron = rule.onNodeWithTag("space-chevron-host:lagoon", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val plus = rule.onNodeWithTag("space-new-lagoon", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the chevron is right of the host's name", hostChevron.left > host.left + host.width / 2)
        assertTrue("the + is rightmost, the chevron directly left of it", hostChevron.right <= plus.left && plus.right > hostChevron.right)
        for (key in listOf("session:lagoon/notes", "workspace:lagoon/herdr:main/w1")) {
            val row = rule.onNodeWithTag(if (key.startsWith("session")) "space-session-lagoon/notes" else "space-herdr-workspace-main-w1").fetchSemanticsNode().boundsInRoot
            val chevron = rule.onNodeWithTag("space-chevron-$key", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue("$key: chevron in the right third", chevron.left > row.left + row.width * 2 / 3)
            assertTrue("$key: chevron is the rightmost element", row.right - chevron.right < 72f)
        }
    }
}
