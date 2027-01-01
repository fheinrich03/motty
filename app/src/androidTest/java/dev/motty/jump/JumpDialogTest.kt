package dev.motty.jump

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.MainActivity
import dev.motty.MottyViewModel
import dev.motty.data.AppSettings
import dev.motty.data.HomeView
import dev.motty.features.Features
import dev.motty.nav.Route
import dev.motty.terminal.TerminalSession
import dev.motty.ui.Screenshots
import dev.motty.ui.TerminalScreen
import dev.motty.ui.design.MottyTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The jump dialog over the sample machines (devbox with tmux sessions, mini with herdr): it opens
 * from Home's search button and from the terminal's top bar (button and a swipe up on the bar),
 * one query narrows the whole tree by name, kind and agent, and a tap on a row opens its target.
 */
@RunWith(AndroidJUnit4::class)
class JumpDialogTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val model: MottyViewModel get() = ViewModelProvider(rule.activity)[MottyViewModel::class.java]

    @Before
    fun spacesHome() {
        Features.inboxOverride = Features.agents
        rule.runOnUiThread {
            model.homeView = HomeView.SPACES
            model.nav.home()
        }
        rule.waitForIdle()
    }

    @After
    fun reset() {
        Features.inboxOverride = null
        rule.runOnUiThread {
            AppSettings.tapOpens.reset()
            model.nav.home()
        }
    }

    private fun openFromHome() {
        rule.onNodeWithTag("home-jump").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("jump-dialog").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun type(query: String) {
        rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("jump-field"))).performTextInput(query)
        rule.waitForIdle()
    }

    /** The dialog's row with [title]; Home below it still has its own texts. */
    private fun row(title: String) = rule.onNode(hasText(title) and hasAnyAncestor(hasTestTag("jump-dialog")))

    private fun assertRow(title: String, shown: Boolean) {
        if (shown) {
            rule.onNodeWithTag("jump-list").performScrollToNode(hasText(title))
            row(title).assertExists()
        } else {
            row(title).assertDoesNotExist()
        }
    }

    @Test
    fun homeButtonOpensATreeOfEveryMachine() {
        openFromHome()
        // Machines with their sessions below them, as Spaces lists them.
        for (title in listOf("devbox", "motty", "mini", "kanzlei")) assertRow(title, shown = true)
        Screenshots.take("jump-dialog")
    }

    @Test
    fun claudeNarrowsToClaudeSessionsAndTappingOneOpensIt() {
        openFromHome()
        type("claude")
        assertRow("Fix the flaky reconnect test", shown = true)
        assertRow("Back up the NAS config", shown = true)
        // Codex and OpenCode agents are gone, and so are rows above nothing.
        assertRow("Which PDF library?", shown = false)
        assertRow("Merge conflicting notes", shown = false)
        Screenshots.take("jump-dialog-claude")

        rule.onNodeWithTag("jump-list").performScrollToNode(hasText("Fix the flaky reconnect test"))
        row("Fix the flaky reconnect test").performClick()
        rule.waitForIdle()
        assertFalse("the dialog closes", model.nav.jumpOpen)
        rule.onAllNodesWithTag("jump-dialog").assertCountEquals(0)
        // A sample agent opens its Chat View, as a tap in Spaces does.
        assertEquals(Route.Chat("a3"), model.nav.current)
    }

    @Test
    fun aKindFindsTerminalsAndAnotherAgent() {
        openFromHome()
        type("terminal")
        assertRow("gradle", shown = true)
        assertRow("Fix the flaky reconnect test", shown = false)
        // Case does not matter; a query nothing matches says so.
        rule.onNodeWithTag("jump-close").performClick()
        openFromHome()
        type("CODEX")
        assertRow("Which PDF library?", shown = true)
        assertRow("Fix the flaky reconnect test", shown = false)
        rule.onNodeWithTag("jump-close").performClick()
        openFromHome()
        type("zzzz")
        rule.onNodeWithTag("jump-empty").assertExists()
    }

    @Test
    fun closeAndBackLeaveTheDialog() {
        openFromHome()
        rule.onNodeWithTag("jump-close").performClick()
        rule.waitForIdle()
        assertFalse(model.nav.jumpOpen)
        openFromHome()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertFalse(model.nav.jumpOpen)
        assertEquals(Route.Home, model.nav.current)
    }

    @Test
    fun theTerminalTopBarOffersTheButtonAndASwipeUp() {
        var opened = 0
        TerminalSession().use { session ->
            rule.runOnUiThread {
                rule.activity.setContent {
                    MottyTheme {
                        CompositionLocalProvider(LocalJumpToSession provides { opened++ }) {
                            // Room above the bar, so a swipe up can be longer than the bar is high.
                            Box(Modifier.padding(top = 200.dp)) {
                                TerminalScreen(session, "test", connected = true, onDisconnect = {})
                            }
                        }
                    }
                }
            }
            rule.onNodeWithTag("session-jump").performClick()
            assertEquals(1, opened)

            val bar = rule.onNodeWithTag("session-top-bar")
            bar.performTouchInput {
                val x = width / 2f
                swipe(Offset(x, height - 1f), Offset(x, height - 1f - 300f), durationMillis = 300)
            }
            rule.waitForIdle()
            assertTrue("a swipe up on the bar opens the dialog", opened >= 2)
        }
    }

    @Test
    fun aScreenWithoutTheDialogHasNoButton() {
        TerminalSession().use { session ->
            rule.runOnUiThread {
                rule.activity.setContent { MottyTheme { TerminalScreen(session, "test", connected = true, onDisconnect = {}) } }
            }
            rule.onAllNodesWithTag("session-jump").assertCountEquals(0)
        }
    }
}
