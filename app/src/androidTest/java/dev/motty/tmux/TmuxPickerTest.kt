package dev.motty.tmux

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.features.Features
import dev.motty.ui.design.MottyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The session picker sheet: every way out answers exactly once with the right session. */
@RunWith(AndroidJUnit4::class)
class TmuxPickerTest {
    @get:Rule
    val rule = createComposeRule()

    private val now = System.currentTimeMillis() / 1000
    private val sessions = listOf(TmuxSession("work", 2, 1, now), TmuxSession("motty", 1, 0, now - 600))
    private val answers = mutableListOf<String?>()

    private fun show() {
        rule.setContent {
            MottyTheme { TmuxPickerDialog(TmuxPickerRequest("devbox", sessions)) { answers += it } }
        }
        rule.onNodeWithTag("session-picker").assertExists()
    }

    @Test
    fun picksAnExistingSession() {
        show()
        rule.onNodeWithText("work").performClick()
        rule.runOnIdle { assertEquals(listOf<String?>("work"), answers) }
    }

    @Test
    fun startsANewSessionWithAFreeName() {
        show()
        rule.onNodeWithText("Start").performClick()
        rule.runOnIdle { assertEquals(listOf<String?>("motty-2"), answers) }
    }

    @Test
    fun skipMeansPlainShell() {
        show()
        rule.onNodeWithText("Skip").performClick()
        rule.runOnIdle { assertEquals(listOf<String?>(null), answers) }
    }

    @Test
    fun backMeansPlainShell() {
        show()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitUntil(5_000) { answers.isNotEmpty() }
        rule.runOnIdle { assertEquals(listOf<String?>(null), answers) }
    }

    @Test
    fun herdrAndRecentTabsCompose() {
        show()
        rule.onNodeWithText("Herdr").performClick()
        rule.onNodeWithText(Features.picker.herdr("devbox").first().name).assertExists()
        rule.onNodeWithText("Recent").performClick()
        rule.onNodeWithText(Features.picker.recent("devbox").first().name).assertExists()
        rule.runOnIdle { assertEquals(emptyList<String?>(), answers) }
    }
}
