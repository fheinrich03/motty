package dev.motty.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.MainActivity
import dev.motty.MottyViewModel
import dev.motty.data.HomeStyle
import dev.motty.features.Features
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.nav.Status
import dev.motty.ui.design.PREVIEW_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Composes every destination and sheet, and taps through the main flows. */
@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val model: MottyViewModel get() = ViewModelProvider(rule.activity)[MottyViewModel::class.java]

    @After
    fun resetHome() {
        rule.runOnUiThread {
            model.homeStyle = HomeStyle.TERMINAL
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
            if (route.status == Status.PREVIEW) rule.onAllNodesWithTag(PREVIEW_TAG).onFirst().assertExists()
            Screenshots.take("route-%02d-%s".format(index, route))
        }
    }

    @Test
    fun bothHomeStylesCompose() {
        for (style in HomeStyle.entries) {
            rule.runOnUiThread {
                model.homeStyle = style
                model.nav.home()
            }
            rule.waitForIdle()
            rule.onNodeWithContentDescription("Settings").assertIsDisplayed()
            Screenshots.take("home-$style")
        }
        rule.onNodeWithTag("home-Spaces").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("usage-pill").performClick()
        rule.onNodeWithTag("sheet").assertExists()
    }

    @Test
    fun everySheetComposes() {
        val sheets = listOf(
            Sheet.NewHost,
            Sheet.Connect,
            Sheet.AgentMenu(Features.agents.agents.first().id),
            Sheet.ChiefSetup,
            Sheet.Usage,
            Sheet.WebServers,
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
        rule.onNodeWithText("Home & inbox").performScrollTo().performClick()
        rule.onNodeWithTag("style-agent").performClick()
        assertEquals(HomeStyle.AGENT, model.homeStyle)
        pressBack()
        pressBack()
        assertEquals(Route.Home, model.nav.current)
        rule.onNodeWithTag("home-Inbox").assertIsDisplayed()
    }

    @Test
    fun agentFlowTapThroughAndBack() {
        val agent = Features.agents.agents.first { !it.archived }
        show(Route.Inbox)
        rule.onNodeWithTag("agent-${agent.id}").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(Route.AgentDetail(agent.id), model.nav.current)
        rule.onNodeWithText("Open Chat View").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(Route.Chat(agent.id), model.nav.current)
        rule.onNodeWithContentDescription("Diff").performClick()
        rule.waitForIdle()
        assertEquals(Route.Code(), model.nav.current)
        rule.onNodeWithText("History").performClick()
        rule.onNodeWithText("Branches").performClick()
        rule.waitForIdle()
        pressBack()
        assertEquals(Route.Chat(agent.id), model.nav.current)
        pressBack()
        assertEquals(Route.AgentDetail(agent.id), model.nav.current)
        pressBack()
        assertEquals(Route.Inbox, model.nav.current)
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
