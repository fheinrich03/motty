package dev.motty.terminal

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs libghostty-vt through the JNI bridge on a device, to catch load and layout errors. */
@RunWith(AndroidJUnit4::class)
class GhosttyTerminalTest {
    @Test
    fun reportsLibraryVersion() {
        assertEquals("1.1.0", GhosttyTerminal.libraryVersion)
    }

    @Test
    fun writesStyledTextIntoTheGrid() {
        GhosttyTerminal(20, 5).use { terminal ->
            terminal.write("hi\u001b[31mX\u001b[0m\r\n\u4e16".toByteArray())
            val snapshot = TerminalSnapshot()
            terminal.snapshot(snapshot)

            assertEquals(20, snapshot.cols)
            assertEquals(5, snapshot.rows)
            assertEquals('h'.code, snapshot.codepoint(0))
            assertEquals('i'.code, snapshot.codepoint(1))
            assertEquals('X'.code, snapshot.codepoint(2))
            assertTrue(snapshot.flags(2) and TerminalSnapshot.FLAG_HAS_FG != 0)
            assertNotEquals(snapshot.defaultForeground, snapshot.foreground(2))

            val wide = (snapshot.flags(20) shr TerminalSnapshot.WIDE_SHIFT) and TerminalSnapshot.WIDE_MASK
            assertEquals(0x4e16, snapshot.codepoint(20))
            assertEquals(TerminalSnapshot.WIDE_WIDE, wide)
            assertEquals(2, snapshot.cursorX)
            assertEquals(1, snapshot.cursorY)
        }
    }

    @Test
    fun resizesTheGrid() {
        GhosttyTerminal(80, 24).use { terminal ->
            terminal.resize(100, 30, 10, 20)
            val snapshot = TerminalSnapshot()
            terminal.snapshot(snapshot)
            assertEquals(100, snapshot.cols)
            assertEquals(30, snapshot.rows)
        }
    }

    @Test
    fun answersCursorPositionReport() {
        GhosttyTerminal(80, 24).use { terminal ->
            val reply = terminal.write("ab\u001b[6n".toByteArray())
            assertEquals("\u001b[1;3R", reply?.decodeToString())
        }
    }

    @Test
    fun encodesCtrlC() {
        GhosttyTerminal(80, 24).use { terminal ->
            val bytes = terminal.encodeKey(TerminalKey.forChar('c')!!, TerminalMods.CTRL, "c")
            assertArrayEquals(byteArrayOf(3), bytes)
        }
    }

    @Test
    fun encodesArrowKeysForTheCursorKeyMode() {
        GhosttyTerminal(80, 24).use { terminal ->
            assertEquals("\u001b[A", terminal.encodeKey(TerminalKey.UP)?.decodeToString())
            terminal.write("\u001b[?1h".toByteArray())
            assertEquals("\u001bOA", terminal.encodeKey(TerminalKey.UP)?.decodeToString())
        }
    }
}
