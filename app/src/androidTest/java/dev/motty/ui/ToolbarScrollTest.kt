package dev.motty.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.terminal.TerminalSession
import dev.motty.ui.design.MottyTheme
import dev.motty.voice.AudioSource
import dev.motty.voice.Dictation
import dev.motty.voice.LanguageChoice
import dev.motty.voice.MicrophoneSource
import dev.motty.voice.SpeechEngine
import dev.motty.voice.Transcript
import dev.motty.voice.VoiceModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

/**
 * The key bar under the terminal is replaced by the dictation bar while dictation runs. Where the
 * user had scrolled it to must still be the position when the keys come back after sending.
 */
@RunWith(AndroidJUnit4::class)
class ToolbarScrollTest {
    @get:Rule
    val rule = createComposeRule()

    private fun scrollOffset(toolbar: SemanticsNodeInteraction): Float =
        toolbar.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()

    @Test
    fun theToolbarKeepsItsScrollPositionAcrossDictation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val heard = AtomicReference<String>()
        // Silence instead of the microphone, a fixed sentence instead of the model.
        Dictation.source = {
            object : AudioSource {
                override fun start() = Unit

                override fun read(buffer: FloatArray): Int {
                    Thread.sleep(50)
                    buffer.fill(0f)
                    return buffer.size
                }

                override fun stop() = Unit
            }
        }
        Dictation.engine = { SpeechEngine { _, _, _ -> Transcript("hello from the microphone", LanguageChoice("en", sure = false)) } }
        try {
            TerminalSession().use { session ->
                rule.setContent { MottyTheme { TerminalScreen(session, "test", connected = true, onDisconnect = {}) } }
                rule.onNodeWithTag("toolbar-scroll").performTouchInput { swipeLeft() }
                rule.waitForIdle()
                val before = scrollOffset(rule.onNodeWithTag("toolbar-scroll"))
                assertTrue("the keys should be wider than the screen and scroll, offset $before", before > 0f)

                // The screen's own dictation owner is "terminal"; start it the way the Dictate key does.
                rule.runOnUiThread {
                    Dictation.start(context, "terminal", onText = { heard.set(it) }, onError = { heard.set("error: $it") })
                }
                rule.waitUntil(10_000) { rule.onAllNodesWithTag("dictation-bar").fetchSemanticsNodes().isNotEmpty() }
                rule.onAllNodesWithTag("toolbar-scroll").assertCountEquals(0)

                rule.runOnUiThread { Dictation.stop() }
                rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag("toolbar-scroll")).fetchSemanticsNodes().isNotEmpty() }
                rule.waitUntil(10_000) { heard.get() != null }
                assertEquals("hello from the microphone", heard.get())
                rule.waitForIdle()
                assertEquals(before, scrollOffset(rule.onNodeWithTag("toolbar-scroll")), 0.5f)
            }
        } finally {
            Dictation.cancel()
            Dictation.source = { MicrophoneSource(it.applicationContext) }
            Dictation.engine = { VoiceModels.engine(it) }
        }
    }
}
