package dev.motty.features.chat

import android.os.ParcelFileDescriptor
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.ui.agents.ChatActions
import dev.motty.ui.agents.LiveComposer
import dev.motty.ui.design.MottyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Chat View composer with a keyboard in the way: the text field stops growing and scrolls
 * inside itself, so the Send button stays on screen and clickable for short and long text.
 * Without a keyboard on screen the window is made as short as a phone with one.
 */
@RunWith(AndroidJUnit4::class)
class ComposerKeyboardTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val actions = ChatActions(back = {}, open = {}, webServers = {}, terminal = null)

    private fun chat(name: String) = LiveChat.get(context, ChatTarget("no-such-host-$name", tmuxSession = name))

    private val composerField get() = rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("chat-composer")))

    private fun longText() = (1..40).joinToString("\n") { "line $it of a long message" }

    /** Room for a keyboard taken away by hand: the screen is only this tall. */
    @Test
    fun sendStaysInsideAShortWindowForShortAndLongText() {
        val chat = chat("short-window")
        rule.setContent {
            MottyTheme {
                Box(Modifier.fillMaxWidth().height(320.dp).testTag("window")) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth())
                        LiveComposer(chat, actions)
                    }
                }
            }
        }
        for (text in listOf("short", longText())) {
            composerField.performTextInput(text)
            rule.waitForIdle()
            assertSendInside("window")
            rule.onNodeWithTag("chat-send").assertIsDisplayed().performClick()
            rule.waitForIdle()
        }
        assertEquals(2, chat.pending.size)
    }

    /** The real soft keyboard, as on the phone; skipped where the emulator has none to show. */
    @Test
    fun sendStaysAboveTheKeyboardForShortAndLongText() {
        val chat = chat("real-keyboard")
        // The emulator counts as having a hardware keyboard and hides the soft one; the setting is
        // put back afterwards, because a keyboard on screen would change every later test.
        val before = shell("settings get secure show_ime_with_hard_keyboard").trim()
        shell("settings put secure show_ime_with_hard_keyboard 1")
        try {
            checkWithRealKeyboard(chat)
        } finally {
            rule.runOnUiThread {
                WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView).hide(WindowInsetsCompat.Type.ime())
            }
            shell("settings put secure show_ime_with_hard_keyboard ${if (before == "1") 1 else 0}")
        }
    }

    private fun checkWithRealKeyboard(chat: LiveChat) {
        rule.runOnUiThread {
            rule.activity.enableEdgeToEdge()
            rule.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        rule.setContent {
            MottyTheme {
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().testTag("window")) {
                    Box(Modifier.weight(1f).fillMaxWidth())
                    LiveComposer(chat, actions)
                }
            }
        }
        composerField.performClick()
        rule.runOnUiThread {
            WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView).show(WindowInsetsCompat.Type.ime())
        }
        val shown = waitForKeyboard()
        assumeTrue("this emulator shows no soft keyboard", shown)
        for (text in listOf("short", longText())) {
            composerField.performTextInput(text)
            rule.waitForIdle()
            val keyboardTop = rootHeight() - keyboardHeight()
            val send = rule.onNodeWithTag("chat-send").fetchSemanticsNode().boundsInRoot
            assertTrue("Send ends at ${send.bottom}, the keyboard starts at $keyboardTop", send.bottom <= keyboardTop + 1)
            rule.onNodeWithTag("chat-send").assertIsDisplayed().performClick()
            rule.waitForIdle()
        }
        assertEquals(2, chat.pending.size)
    }

    private fun assertSendInside(windowTag: String) {
        val window = rule.onNodeWithTag(windowTag).fetchSemanticsNode().boundsInRoot
        val send = rule.onNodeWithTag("chat-send").fetchSemanticsNode().boundsInRoot
        val field = rule.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot
        assertTrue("Send $send outside the window $window", send.top >= window.top && send.bottom <= window.bottom + 1)
        assertTrue("the text field $field reaches into Send $send", field.bottom <= send.top + 1)
    }

    private fun rootHeight() = rule.activity.window.decorView.height

    private fun keyboardHeight() =
        ViewCompat.getRootWindowInsets(rule.activity.window.decorView)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0

    private fun waitForKeyboard(): Boolean {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            rule.waitForIdle()
            if (keyboardHeight() > 0) return true
            Thread.sleep(250)
        }
        return false
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }
}
