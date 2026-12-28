package dev.motty.input

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.TerminalTransport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream

/** Shortcuts and volume keys through a real libghostty-vt encoder to a fake transport. */
@RunWith(AndroidJUnit4::class)
class KeySendingTest {
    private val transport = RecordingTransport()
    private val session = TerminalSession()
    private val settings = InputSettings()

    @Before
    fun attach() {
        session.attach(transport) {}
    }

    @After
    fun close() {
        session.close()
    }

    @Test
    fun sendsTmuxShortcutsWithThePrefix() {
        send("Prefix c")
        assertSent("\u0002c")
    }

    @Test
    fun sendsAnotherPrefix() {
        val steps = KeyNotation.parse("Prefix %", settings.copy(tmuxPrefix = "C-a").prefixSteps)!!
        session.sendSteps(steps)
        assertSent("\u0001%")
    }

    @Test
    fun sendsAgentKeys() {
        send("S-Tab")
        assertSent("\u001b[Z")
    }

    @Test
    fun sendsTextAndEnter() {
        send("\"/compact\" Enter")
        assertSent("/compact\r")
    }

    @Test
    fun shortcutsIgnoreLatchedModifiers() {
        session.ctrlLatched = true
        send("Prefix c")
        assertSent("\u0002c")
        assertFalse(session.ctrlLatched)
    }

    @Test
    fun toolbarArrowKeepsLatchedCtrl() {
        session.ctrlLatched = true
        QuickKey.LEFT.press(session, settings.prefixSteps)
        assertSent("\u001b[1;5D")
    }

    @Test
    fun volumeDownLatchesCtrlByDefault() {
        assertTrue(VolumeKeys.handle(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN), settings, session))
        assertTrue(VolumeKeys.handle(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_DOWN), settings, session))
        assertTrue(session.ctrlLatched)
        session.typeText("c")
        assertSent("\u0003")
    }

    @Test
    fun volumeUpSendsEscapeOnceWhenHeld() {
        val down = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 0)
        val repeat = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP, 1)
        assertTrue(VolumeKeys.handle(down, settings, session))
        assertTrue(VolumeKeys.handle(repeat, settings, session))
        session.typeText("x")
        assertSent("\u001bx")
    }

    @Test
    fun volumeKeysPassThroughWhenOff() {
        val off = settings.copy(volumeKeys = false)
        assertFalse(VolumeKeys.handle(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN), off, session))
        val systemUp = settings.copy(volumeUp = null)
        assertFalse(VolumeKeys.handle(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP), systemUp, session))
        assertFalse(VolumeKeys.handle(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A), settings, session))
    }

    private fun send(notation: String) = session.sendSteps(KeyNotation.parse(notation, settings.prefixSteps)!!)

    private fun assertSent(expected: String) {
        val deadline = System.currentTimeMillis() + 5000
        while (transport.sent().length < expected.length && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals(expected, transport.sent())
    }

    private class RecordingTransport : TerminalTransport {
        private val hostOutput = PipedOutputStream()
        override val input = PipedInputStream(hostOutput)
        private val written = ByteArrayOutputStream()

        fun sent(): String = synchronized(written) { written.toByteArray().decodeToString() }

        override fun write(bytes: ByteArray) {
            synchronized(written) { written.write(bytes) }
        }

        override fun resize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) = Unit

        override fun close() = hostOutput.close()
    }
}
