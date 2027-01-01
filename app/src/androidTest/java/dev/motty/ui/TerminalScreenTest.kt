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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Composes the terminal screen with its toolbar, panel and settings on a device. */
@RunWith(AndroidJUnit4::class)
class TerminalScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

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
