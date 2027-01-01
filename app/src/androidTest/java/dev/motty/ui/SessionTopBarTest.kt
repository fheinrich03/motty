package dev.motty.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.MainActivity
import dev.motty.terminal.TerminalSession
import dev.motty.ui.design.MottyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The bar above Terminal View and Chat View: back and the view toggle are in the terminal, the
 * toggle is gone from the key toolbar, and switching views leaves the bar where it was.
 */
@RunWith(AndroidJUnit4::class)
class SessionTopBarTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun terminalViewShowsBackAndTheToggleInTheTopBar() {
        var minimized = 0
        var openedChat = 0
        TerminalSession().use { session ->
            rule.runOnUiThread {
                rule.activity.setContent {
                    MottyTheme {
                        TerminalScreen(
                            session,
                            "test",
                            connected = true,
                            onDisconnect = {},
                            onMinimize = { minimized++ },
                            onOpenChat = { openedChat++ },
                        )
                    }
                }
            }
            for (tag in listOf("session-top-bar", "session-back", "session-view-chat", "session-view-terminal", "session-diff", "session-web-preview", "session-overflow")) {
                rule.onNodeWithTag(tag).assertExists()
            }
            rule.onNodeWithTag("session-view-terminal").assertIsSelected()
            rule.onNodeWithTag("session-view-chat").assertIsNotSelected()

            // The key toolbar keeps input helpers only.
            rule.onNodeWithTag("terminal-toolbar").assertExists()
            rule.onAllNodes(hasContentDescription("Chat View") and hasAnyAncestor(hasTestTag("terminal-toolbar"))).assertCountEquals(0)
            rule.onAllNodesWithTag("toolbar-chat-view").assertCountEquals(0)

            rule.onNodeWithTag("session-view-chat").performClick()
            assertEquals(1, openedChat)
            rule.onNodeWithTag("session-view-terminal").performClick()
            assertEquals("the selected view does not switch to itself", 1, openedChat)

            rule.onNodeWithTag("session-back").performClick()
            assertEquals(1, minimized)
        }
    }

    @Test
    fun terminalWithoutClaudeCodeHasNoToggle() {
        TerminalSession().use { session ->
            rule.runOnUiThread {
                rule.activity.setContent {
                    MottyTheme { TerminalScreen(session, "test", connected = true, onDisconnect = {}) }
                }
            }
            rule.onNodeWithTag("session-back").assertExists()
            rule.onAllNodesWithTag("session-view-chat").assertCountEquals(0)
            rule.onAllNodesWithTag("session-view-terminal").assertCountEquals(0)
        }
    }

    @Test
    fun overflowMenuListsSessionsAndHistory() {
        TerminalSession().use { session ->
            rule.runOnUiThread {
                rule.activity.setContent {
                    MottyTheme { TerminalScreen(session, "test", connected = true, onDisconnect = {}, sidebar = {}) }
                }
            }
            rule.onNodeWithTag("session-overflow").performClick()
            rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("More")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Sessions").assertExists()
            rule.onNodeWithText("History").assertExists()
        }
    }

    @Test
    fun switchingViewsKeepsTheBarInPlace() {
        var current by mutableStateOf(SessionView.TERMINAL)
        rule.runOnUiThread {
            rule.activity.setContent {
                MottyTheme {
                    Column(Modifier.safeDrawingPadding()) {
                        SessionTopBar(
                            title = "test",
                            label = if (current == SessionView.TERMINAL) "Terminal · SSH" else "Claude Code · project · opus",
                            current = current,
                            onBack = {},
                            onSwitchView = { current = if (current == SessionView.TERMINAL) SessionView.CHAT else SessionView.TERMINAL },
                            onOpenCode = {},
                            onOpenPreview = {},
                            menu = emptyList(),
                        )
                    }
                }
            }
        }
        val before = rule.onNodeWithTag("session-top-bar").getBoundsInRoot()
        val toggleBefore = rule.onNodeWithTag("session-view-chat").getBoundsInRoot()
        rule.onNodeWithTag("session-view-terminal").assertIsSelected()

        rule.onNodeWithTag("session-view-chat").performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("session-view-chat").assertIsSelected()
        assertEquals(before, rule.onNodeWithTag("session-top-bar").getBoundsInRoot())
        assertEquals(toggleBefore, rule.onNodeWithTag("session-view-chat").getBoundsInRoot())
    }
}
