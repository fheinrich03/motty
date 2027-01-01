package dev.motty.ui

import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.MainActivity
import dev.motty.features.Features
import dev.motty.session.SessionTarget
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.render.TerminalSurfaceView
import dev.motty.ui.terminal.LiveTarget
import dev.motty.ui.terminal.SessionSidebar
import dev.motty.ui.design.MottyTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The sidebar opens over the terminal, switches views, and hands focus back when it closes. */
@RunWith(AndroidJUnit4::class)
class SessionSidebarTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @After
    fun realInbox() {
        Features.inboxOverride = null
    }

    @Test
    fun opensSwitchesAndClosesBackToTheTerminal() {
        // The sidebar lists what the inbox reports; here the sample hosts, not the test hosts.
        Features.inboxOverride = Features.agents
        TerminalSession().use { session ->
            rule.runOnUiThread {
                rule.activity.setContent {
                    MottyTheme {
                        TerminalScreen(
                            session,
                            "test",
                            connected = true,
                            onDisconnect = {},
                            sidebar = { close ->
                                SessionSidebar(LiveTarget("test", SessionTarget.Tmux("motty"), connected = true), onClose = close)
                            },
                        )
                    }
                }
            }
            rule.onNodeWithTag("session-overflow").performClick()
            rule.onNodeWithText("Sessions").performClick()
            rule.onNodeWithTag("sidebar").assertExists()
            rule.onNodeWithTag("sidebar-live").assertExists()
            rule.onNodeWithContentDescription("Inbox").performClick()
            rule.onNodeWithContentDescription("Workspaces").performClick()
            rule.onNodeWithTag("rail-devbox").performClick()
            rule.onNodeWithText("motty").assertExists()

            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
            rule.onNodeWithTag("sidebar").assertDoesNotExist()
            rule.waitUntil(5_000) { rule.activity.currentFocus is TerminalSurfaceView }
        }
    }
}
