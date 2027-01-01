package dev.motty.ui

import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.MainActivity
import dev.motty.terminal.TerminalSession
import dev.motty.ui.design.MottyTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The terminal's keyboard key on a device, in its own class: its compose rule stays out of [TerminalScreenTest]. */
@RunWith(AndroidJUnit4::class)
class TerminalKeyboardTest {
    @get:Rule
    val compose = createEmptyComposeRule()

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
}
