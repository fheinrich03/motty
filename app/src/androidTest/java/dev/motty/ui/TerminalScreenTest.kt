package dev.motty.ui

import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.MainActivity
import dev.motty.input.InputSettings
import dev.motty.input.Shortcut
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.render.TerminalSurfaceView
import dev.motty.ui.design.MottyTheme
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Composes the terminal screen with its toolbar, panel and settings on a device. */
@RunWith(AndroidJUnit4::class)
class TerminalScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /**
     * MT-31: the keyboard key says what a tap does from the keyboard the screen really shows,
     * also after something else closed it (Chat View, the sidebar): never "Hide keyboard" while
     * it is hidden. Holds whether or not this emulator shows a soft keyboard at all.
     */
    @Test
    fun keyboardKeyFollowsTheRealKeyboard() {
        TerminalSession().use { session ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent { MottyTheme { TerminalScreen(session, "test", connected = true, onDisconnect = {}) } }
                }
                fun imeVisible(): Boolean {
                    var visible = false
                    scenario.onActivity { activity ->
                        visible = ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                    }
                    return visible
                }
                fun assertKeyMatches(step: String) {
                    // The inset animation takes a moment; the label must settle on the real state.
                    val deadline = System.currentTimeMillis() + 5000
                    var matches = false
                    while (!matches && System.currentTimeMillis() < deadline) {
                        val label = if (imeVisible()) "Hide keyboard" else "Show keyboard"
                        matches = compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
                        if (!matches) Thread.sleep(200)
                    }
                    assertTrue("keyboard key does not match the keyboard after $step (visible=${imeVisible()})", matches)
                }
                compose.waitUntil(5000) { compose.onAllNodesWithContentDescription("Show keyboard").fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithContentDescription("Hide keyboard").fetchSemanticsNodes().isNotEmpty() }
                assertKeyMatches("opening")
                compose.onNodeWithTag("toolbar-keyboard").performClick()
                assertKeyMatches("the first tap")
                compose.onNodeWithTag("toolbar-keyboard").performClick()
                assertKeyMatches("the second tap")
                // Something else closes the keyboard, as switching to Chat View and back did.
                scenario.onActivity { activity ->
                    activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
                }
                assertKeyMatches("hiding it from outside")
                compose.onNodeWithTag("toolbar-keyboard").performClick()
                assertKeyMatches("the tap after that")
            }
        }
    }

    @Test
    fun volumeDownLatchesCtrlWhileTheTerminalHasFocus() {
        TerminalSession().use { session ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent { MottyTheme { TerminalScreen(session, "test", connected = true, onDisconnect = {}) } }
                }
                val deadline = System.currentTimeMillis() + 5000
                var focused = false
                while (!focused && System.currentTimeMillis() < deadline) {
                    scenario.onActivity { focused = it.currentFocus is TerminalSurfaceView }
                    if (!focused) Thread.sleep(100)
                }
                assertTrue("terminal view never took focus", focused)

                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_VOLUME_DOWN)
                instrumentation.waitForIdleSync()
                assertTrue(session.ctrlLatched)
            }
        }
    }

    @Test
    fun composesTheShortcutPanelAndSettings() {
        TerminalSession().use { session ->
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val settings = InputSettings(shortcuts = listOf(Shortcut("Compact", "\"/compact\" Enter")))
                for (group in listOf("tmux", "claude", "codex", "opencode", "custom")) {
                    scenario.onActivity { activity ->
                        activity.setContent {
                            MottyTheme {
                                Column {
                                    TerminalToolbar(session, settings.copy(panelGroup = group), true, {}, {}, {})
                                    InputSettingsScreen(settings, onChange = {}, onClose = {})
                                }
                            }
                        }
                    }
                    instrumentation.waitForIdleSync()
                }
            }
        }
    }
}
