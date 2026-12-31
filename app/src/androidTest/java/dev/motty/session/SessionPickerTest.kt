package dev.motty.session

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.features.Features
import dev.motty.herdr.HerdrSession
import dev.motty.herdr.HerdrWorkspace
import dev.motty.tmux.TmuxSession
import dev.motty.ui.design.MottyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The session picker sheet: every way out answers exactly once with the right session. */
@RunWith(AndroidJUnit4::class)
class SessionPickerTest {
    @get:Rule
    val rule = createComposeRule()

    private val now = System.currentTimeMillis() / 1000
    private val tmux = listOf(TmuxSession("work", 2, 1, now), TmuxSession("motty", 1, 0, now - 600))
    private val herdr = listOf(
        HerdrSession(
            "default",
            listOf(
                HerdrWorkspace("w1", "site", focused = true, tabs = 2, agentStatus = "working"),
                HerdrWorkspace("w2", "pipeline", focused = false, tabs = 1, agentStatus = "idle"),
            ),
        ),
        HerdrSession("ops", emptyList()),
    )
    private val answers = mutableListOf<SessionTarget?>()

    private fun show(request: SessionPickerRequest = SessionPickerRequest("devbox", tmux, herdr)) {
        rule.setContent {
            MottyTheme { SessionPickerDialog(request) { answers += it } }
        }
        rule.onNodeWithTag("session-picker").assertExists()
    }

    @Test
    fun picksAnExistingSession() {
        show()
        rule.onNodeWithText("work").performClick()
        rule.runOnIdle { assertEquals(listOf<SessionTarget?>(SessionTarget.Tmux("work")), answers) }
    }

    @Test
    fun startsANewSessionWithAFreeName() {
        show()
        rule.onNodeWithText("Start").performClick()
        rule.runOnIdle { assertEquals(listOf<SessionTarget?>(SessionTarget.Tmux("motty-2")), answers) }
    }

    @Test
    fun skipMeansPlainShell() {
        show()
        rule.onNodeWithText("Skip").performClick()
        rule.runOnIdle { assertEquals(listOf<SessionTarget?>(null), answers) }
    }

    @Test
    fun backMeansPlainShell() {
        show()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitUntil(5_000) { answers.isNotEmpty() }
        rule.runOnIdle { assertEquals(listOf<SessionTarget?>(null), answers) }
    }

    @Test
    fun picksAHerdrWorkspace() {
        show()
        rule.onNodeWithText("Herdr").performClick()
        rule.onNodeWithText("Focused").assertExists()
        rule.onNodeWithText("default · 2 tabs · working").assertExists()
        rule.onNodeWithText("pipeline").performClick()
        rule.runOnIdle { assertEquals(listOf<SessionTarget?>(SessionTarget.Herdr("default", workspace = "w2")), answers) }
    }

    @Test
    fun picksAHerdrSessionWithoutWorkspaces() {
        show()
        rule.onNodeWithText("Herdr").performClick()
        rule.onNodeWithText("ops").performClick()
        rule.runOnIdle { assertEquals(listOf<SessionTarget?>(SessionTarget.Herdr("ops")), answers) }
    }

    @Test
    fun opensOnHerdrWhenOnlyHerdrIsInstalled() {
        show(SessionPickerRequest("devbox", tmux = null, herdr = herdr))
        rule.onNodeWithText("Tmux").assertDoesNotExist()
        rule.onNodeWithText("Start").performClick()
        rule.runOnIdle { assertEquals(listOf<SessionTarget?>(SessionTarget.Herdr("motty")), answers) }
    }

    @Test
    fun recentTabComposes() {
        show()
        rule.onNodeWithText("Recent").performClick()
        rule.onNodeWithText(Features.picker.recent("devbox").first().name).assertExists()
        rule.runOnIdle { assertEquals(emptyList<SessionTarget?>(), answers) }
    }
}
