package dev.motty.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.MainActivity
import dev.motty.MottyViewModel
import dev.motty.data.HomeView
import dev.motty.data.UiPrefs
import dev.motty.features.Features
import dev.motty.features.agents.chief
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.nav.Status
import dev.motty.ui.design.PREVIEW_TAG
import dev.motty.ui.home.TapOpens
import dev.motty.data.AppSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Composes every destination and sheet, and taps through the main flows. */
@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val model: MottyViewModel get() = ViewModelProvider(rule.activity)[MottyViewModel::class.java]

    @Before
    fun agentHome() {
        // The inbox shows the sample agents here, not what the test hosts report.
        Features.inboxOverride = Features.agents
        rule.runOnUiThread {
            model.homeView = HomeView.SPACES
            model.nav.home()
        }
        rule.waitForIdle()
    }

    @After
    fun resetHome() {
        Features.inboxOverride = null
        rule.runOnUiThread {
            model.homeView = HomeView.SPACES
            AppSettings.tapOpens.reset()
            model.nav.home()
        }
    }

    private fun show(route: Route) {
        rule.runOnUiThread {
            model.nav.home()
            model.nav.push(route)
        }
        rule.waitForIdle()
    }

    @Test
    fun everyDestinationComposes() {
        val routes = Route.samples(Features.agents.agents.first().id, model.hosts.firstOrNull())
        routes.forEachIndexed { index, route ->
            show(route)
            assertEquals(route, model.nav.current)
            // The label sits inside clickable rows, whose semantics merge their children.
            if (route.status == Status.PREVIEW) rule.onAllNodesWithTag(PREVIEW_TAG, useUnmergedTree = true).onFirst().assertExists()
            Screenshots.take("route-%02d-%s".format(index, route))
        }
    }

    @Test
    fun everyHomeViewComposes() {
        for (view in HomeView.entries) {
            rule.runOnUiThread {
                model.homeView = view
                model.nav.home()
            }
            rule.waitForIdle()
            rule.onNodeWithContentDescription("Settings").assertIsDisplayed()
            Screenshots.take("home-$view")
        }
        rule.onNodeWithTag("home-Spaces").performClick()
        rule.waitForIdle()
        // Usage is sample data: it lives under Preview features, not on Home.
        rule.onNodeWithTag("usage-pill").assertDoesNotExist()
    }

    /**
     * MT-31: the switch in Home's bottom bar picks Inbox, Spaces or Terminals; the choice is saved
     * and Settings › Home shows it. Terminals lists no agents and offers a new host above the bar.
     */
    @Test
    fun homeViewSwitchIsSavedAndFiltersAgents() {
        val agent = Features.agents.agents.first { !it.archived && it.ask != null }
        rule.onNodeWithTag("home-Terminals").performClick()
        rule.waitForIdle()
        assertEquals(HomeView.TERMINALS, model.homeView)
        assertEquals(HomeView.TERMINALS, UiPrefs(rule.activity).homeView)
        rule.onNodeWithTag("home-add-host").assertIsDisplayed()
        rule.onNodeWithTag("home-chief").assertIsDisplayed()
        rule.onNodeWithTag("space-agent-${agent.id}").assertDoesNotExist()
        // Machine rows say what they support in plain text; the host badge is gone.
        rule.onAllNodesWithTag("space-host-kind", useUnmergedTree = true).onFirst().assertExists()
        rule.onAllNodesWithTag("kind-HOST", useUnmergedTree = true).assertCountEquals(0)
        Screenshots.take("home-terminals")

        rule.onNodeWithTag("home-Spaces").performClick()
        rule.waitForIdle()
        assertEquals(HomeView.SPACES, UiPrefs(rule.activity).homeView)
        rule.onNodeWithTag("home-list").performScrollToNode(hasTestTag("space-agent-${agent.id}"))
        rule.onNodeWithTag("space-agent-${agent.id}").assertIsDisplayed()
        // Machine and session rows share one look: icon, name, then the kind as plain text; no badges.
        rule.onAllNodesWithTag("space-host-kind", useUnmergedTree = true).onFirst().assertExists()
        rule.onAllNodesWithTag("space-session-kind", useUnmergedTree = true).onFirst().assertTextEquals("tmux")
        for (badge in listOf("HOST", "HERDR", "TMUX", "SHELL", "WORKSPACE", "OPEN")) {
            rule.onAllNodesWithTag("kind-$badge", useUnmergedTree = true).assertCountEquals(0)
        }

        rule.onNodeWithTag("home-Inbox").performClick()
        rule.waitForIdle()
        assertEquals(HomeView.INBOX, UiPrefs(rule.activity).homeView)
        rule.onAllNodesWithTag("space-host-kind", useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onAllNodesWithText("Inbox").onFirst().assertExists()
    }

    @Test
    fun everySheetComposes() {
        val sheets = listOf(
            Sheet.NewHost,
            Sheet.AgentDetail(Features.agents.agents.first().id),
            Sheet.NewAgent(Features.agents.workspaces.first().key),
            Sheet.ChiefSetup,
            Sheet.Usage,
            Sheet.WebServers,
            Sheet.Devices,
            Sheet.Preview,
            Sheet.History,
        )
        for (sheet in sheets) {
            rule.runOnUiThread { model.nav.sheet = sheet }
            rule.waitForIdle()
            rule.onNodeWithTag("sheet").assertExists()
            Screenshots.take("sheet-$sheet")
            rule.runOnUiThread { model.nav.sheet = null }
            rule.waitForIdle()
        }
    }

    @Test
    fun settingsTapThroughAndBack() {
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Toolbar & shortcuts").performScrollTo().performClick()
        assertEquals(Route.Toolbar, model.nav.current)
        pressBack()
        assertEquals(Route.Settings, model.nav.current)
        rule.onNodeWithText("Home").performScrollTo().performClick()
        rule.onNodeWithTag("home-view-hint").assertIsDisplayed()
        pressBack()
        pressBack()
        assertEquals(Route.Home, model.nav.current)
        rule.onNodeWithTag("home-Inbox").assertIsDisplayed()
    }

    @Test
    fun agentFlowTapThroughAndBack() {
        val agent = Features.agents.agents.first { !it.archived }
        rule.runOnUiThread { AppSettings.tapOpens.value = TapOpens.DETAILS.ordinal }
        show(Route.Inbox)
        rule.onNodeWithTag("agent-${agent.id}").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(Sheet.AgentDetail(agent.id), model.nav.sheet)
        rule.onNodeWithTag("agent-detail").assertExists()
        Screenshots.take("flow-agent-detail")
        rule.runOnUiThread {
            model.nav.sheet = null
            AppSettings.tapOpens.value = TapOpens.SESSION.ordinal
        }
        rule.waitForIdle()
        rule.onNodeWithTag("agent-${agent.id}").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(Route.Chat(agent.id), model.nav.current)
        rule.onNodeWithContentDescription("Diff").performClick()
        rule.waitForIdle()
        assertEquals(Route.Code(), model.nav.current)
        rule.onNodeWithContentDescription("History").performClick()
        rule.onNodeWithContentDescription("Branches").performClick()
        rule.waitForIdle()
        pressBack()
        assertEquals(Route.Chat(agent.id), model.nav.current)
        pressBack()
        assertEquals(Route.Inbox, model.nav.current)
    }

    @Test
    fun spacesShowSampleHostsAndOpenAgents() {
        rule.onNodeWithTag("home-Spaces").performClick()
        rule.waitForIdle()
        val agent = Features.agents.agents.first { !it.archived && it.ask != null }
        rule.onNodeWithTag("home-list").performScrollToNode(hasTestTag("space-agent-${agent.id}"))
        rule.onNodeWithTag("space-agent-${agent.id}").performClick()
        rule.waitForIdle()
        assertEquals(Sheet.AgentDetail(agent.id), model.nav.sheet)
        rule.runOnUiThread { model.nav.sheet = null }
        rule.waitForIdle()
    }

    /** MT-39: jump search on the left, the view switch in the middle, the chat button on the right, in one bar at the bottom. */
    @Test
    fun bottomBarHoldsJumpSwitcherAndChatInThatOrder() {
        val bar = rule.onNodeWithTag("home-bottom-bar")
        bar.assertIsDisplayed()
        val barBounds = bar.fetchSemanticsNode().boundsInRoot
        val jump = rule.onNodeWithTag("home-jump").fetchSemanticsNode().boundsInRoot
        val switcher = rule.onNodeWithTag("home-switcher").fetchSemanticsNode().boundsInRoot
        val chat = rule.onNodeWithTag("home-chief").fetchSemanticsNode().boundsInRoot
        assertTrue("jump, then the switcher", jump.right <= switcher.left)
        assertTrue("the switcher, then chat", switcher.right <= chat.left)
        for (control in listOf(jump, switcher, chat)) {
            assertTrue("inside the bar", control.top >= barBounds.top && control.bottom <= barBounds.bottom && control.left >= barBounds.left && control.right <= barBounds.right)
        }
        // The bar sits at the bottom of the screen; the top row no longer holds these controls.
        assertTrue(barBounds.top > rule.onNodeWithContentDescription("Settings").fetchSemanticsNode().boundsInRoot.bottom)
        for (tag in listOf("home-Inbox", "home-Spaces", "home-Terminals")) rule.onNodeWithTag(tag).assertIsDisplayed()
        rule.onNodeWithTag("home-view-title").assertDoesNotExist()
        rule.onNodeWithTag("home-jump").performClick()
        rule.waitForIdle()
        assertTrue(model.nav.jumpOpen)
    }

    /** MT-39: filter button, host chips and the fixed Devices, Web servers and Settings buttons share one row; no search, Hosts or All button. */
    @Test
    fun filterHostChipsAndHeaderButtonsShareOneRow() {
        rule.onNodeWithTag("home-Spaces").performClick()
        rule.waitForIdle()
        val filter = rule.onNodeWithContentDescription("Filter").fetchSemanticsNode().boundsInRoot
        val settings = rule.onNodeWithContentDescription("Settings").fetchSemanticsNode().boundsInRoot
        val devices = rule.onNodeWithContentDescription("Devices").fetchSemanticsNode().boundsInRoot
        assertTrue("the filter sits left of the fixed buttons", filter.right <= devices.left && devices.right <= settings.left)
        assertTrue("one row", filter.top < settings.bottom && settings.top < filter.bottom)
        rule.onAllNodesWithTag("home-filter-bar").assertCountEquals(1)
        rule.onNodeWithText("All").assertDoesNotExist()
        rule.onNodeWithContentDescription("Search").assertDoesNotExist()
        rule.onNodeWithTag("spaces-hook").assertDoesNotExist()
        rule.onNodeWithContentDescription("motty-host").assertDoesNotExist()
        // Inbox has no hosts to filter: only the fixed buttons remain.
        rule.onNodeWithTag("home-Inbox").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithTag("home-filter-bar").assertCountEquals(0)
        rule.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }

    @Test
    fun qrPairingOpensFromTheNewHostSheet() {
        rule.runOnUiThread { model.nav.sheet = Sheet.NewHost }
        rule.waitForIdle()
        rule.onNodeWithTag("new-host-qr").performClick()
        rule.waitForIdle()
        assertEquals(Route.PairHost, model.nav.current)
        rule.onNodeWithTag("pair-scan").assertIsDisplayed()

        rule.runOnUiThread { model.pair("https://example.com/not-a-code") }
        rule.waitForIdle()
        rule.onNodeWithTag("pair-error").assertIsDisplayed()
        rule.runOnUiThread { model.resetPairing() }
        rule.waitForIdle()

        rule.onNodeWithTag("reachability").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Tailscale on both devices").assertIsDisplayed()
        Screenshots.take("pair-reachability")
    }

    @Test
    fun inboxSegmentListsAgents() {
        rule.onNodeWithTag("home-Inbox").performClick()
        rule.waitForIdle()
        val agent = Features.agents.agents.first { !it.archived }
        rule.onNodeWithTag("home-list").performScrollToNode(hasTestTag("agent-${agent.id}"))
        Screenshots.take("home-inbox")
        val hasChief = Features.agents.chief != null
        rule.onNodeWithTag("home-chief").performClick()
        rule.waitForIdle()
        if (hasChief) assertEquals(Route.Chief, model.nav.current) else assertEquals(Sheet.ChiefSetup, model.nav.sheet)
    }

    @Test
    fun webServerOpensBrowser() {
        rule.onNodeWithContentDescription("Web servers").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("sheet").assertExists()
        rule.onNodeWithTag("server-vite").performClick()
        rule.waitForIdle()
        assertEquals(Route.Browser("vite"), model.nav.current)
        rule.onNodeWithContentDescription("Close").performClick()
        rule.waitForIdle()
        assertEquals(Route.Home, model.nav.current)
    }

    private fun pressBack() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }
}
