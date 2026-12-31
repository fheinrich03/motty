package dev.motty.terminal

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Base64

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

    private fun osc52(text: String) = "\u001b]52;c;${Base64.getEncoder().encodeToString(text.toByteArray())}\u0007"

    @Test
    fun hostSetsTheClipboardWithOsc52() {
        GhosttyTerminal(80, 24).use { terminal ->
            assertNull(terminal.write(osc52("héllo").toByteArray()))
            assertEquals("héllo", (terminal.takeClipboard() as HostClipboard.Text).text)
            assertNull(terminal.takeClipboard())

            // Longer than the parser's fixed buffer, as a tmux copy of a long log would be.
            val long = "x".repeat(20_000)
            terminal.write(osc52(long).toByteArray())
            assertEquals(long, (terminal.takeClipboard() as HostClipboard.Text).text)
        }
    }

    @Test
    fun dropsOversizeClipboardTextAndNeverAnswersReads() {
        GhosttyTerminal(80, 24).use { terminal ->
            terminal.write(osc52("y".repeat(300 * 1024)).toByteArray())
            assertEquals(300 * 1024, (terminal.takeClipboard() as HostClipboard.TooLarge).bytes)
            assertNull(terminal.takeClipboard())

            assertNull(terminal.write("\u001b]52;c;?\u0007".toByteArray()))
            assertNull(terminal.takeClipboard())
        }
    }

    @Test
    fun selectsAndCopiesAWord() {
        GhosttyTerminal(20, 5).use { terminal ->
            terminal.write("hello world\r\nnext".toByteArray())
            assertTrue(terminal.selectWord(7, 0))
            assertEquals("world", terminal.selectionText())
            assertArrayEquals(intArrayOf(6, 0, 10, 0), terminal.selectionBounds())

            val snapshot = TerminalSnapshot()
            terminal.snapshot(snapshot)
            assertTrue(snapshot.flags(6) and TerminalSnapshot.FLAG_SELECTED != 0)
            assertTrue(snapshot.flags(10) and TerminalSnapshot.FLAG_SELECTED != 0)
            assertFalse(snapshot.flags(5) and TerminalSnapshot.FLAG_SELECTED != 0)

            assertFalse(terminal.selectWord(15, 3))
        }
    }

    @Test
    fun movesSelectionEnds() {
        GhosttyTerminal(20, 5).use { terminal ->
            terminal.write("hello world\r\nnext".toByteArray())
            terminal.selectWord(7, 0)

            assertEquals(GhosttyTerminal.SELECTION_START, terminal.moveSelection(GhosttyTerminal.SELECTION_START, 0, 0))
            assertEquals("hello world", terminal.selectionText())
            assertEquals(GhosttyTerminal.SELECTION_END, terminal.moveSelection(GhosttyTerminal.SELECTION_END, 3, 1))
            assertEquals("hello world\nnext", terminal.selectionText())

            // Dragging the start past the end swaps the ends.
            assertEquals(GhosttyTerminal.SELECTION_END, terminal.moveSelection(GhosttyTerminal.SELECTION_START, 4, 1))
            assertArrayEquals(intArrayOf(3, 1, 4, 1), terminal.selectionBounds())

            terminal.clearSelection()
            assertNull(terminal.selectionBounds())
            assertNull(terminal.selectionText())
            assertEquals(-1, terminal.moveSelection(GhosttyTerminal.SELECTION_END, 1, 1))
        }
    }

    @Test
    fun selectionBoundsFollowScrolling() {
        GhosttyTerminal(20, 3).use { terminal ->
            terminal.write("one\r\ntwo\r\nthree".toByteArray())
            terminal.selectWord(1, 0)
            terminal.write("\r\nfour\r\nfive".toByteArray())
            // "one" scrolled into the scrollback, above the visible grid.
            assertArrayEquals(intArrayOf(0, -2, 2, -2), terminal.selectionBounds())
            assertEquals("one", terminal.selectionText())
        }
    }

    @Test
    fun encodesMouseWheelOnlyWhenTheProgramTracksTheMouse() {
        GhosttyTerminal(80, 24).use { terminal ->
            assertFalse(terminal.mouseTracking())
            assertNull(terminal.mouseWheel(-1, 5f, 5f, 10, 20))

            terminal.write("\u001b[?1000h\u001b[?1006h".toByteArray())
            assertTrue(terminal.mouseTracking())
            assertEquals("\u001b[<64;1;1M", terminal.mouseWheel(-1, 5f, 5f, 10, 20)?.decodeToString())
            assertEquals(
                "\u001b[<65;3;3M\u001b[<65;3;3M",
                terminal.mouseWheel(2, 25f, 45f, 10, 20)?.decodeToString(),
            )
        }
    }

    @Test
    fun encodesLeftClickOnlyWhenTheProgramTracksTheMouse() {
        GhosttyTerminal(80, 24).use { terminal ->
            assertNull(terminal.mouseClick(25f, 45f, 10, 20))

            terminal.write("\u001b[?1000h\u001b[?1006h".toByteArray())
            assertEquals("\u001b[<0;3;3M\u001b[<0;3;3m", terminal.mouseClick(25f, 45f, 10, 20)?.decodeToString())
            // Right of and below the grid, as when the view is not a whole number of cells: the last cell.
            assertEquals("\u001b[<0;80;24M\u001b[<0;80;24m", terminal.mouseClick(805f, 485f, 10, 20)?.decodeToString())

            // Without SGR the default format; X10 tracking (mode 9) reports only the press.
            terminal.write("\u001b[?1006l".toByteArray())
            assertEquals("\u001b[M !!\u001b[M#!!", terminal.mouseClick(0f, 0f, 10, 20)?.decodeToString())
            terminal.write("\u001b[?1000l\u001b[?9h".toByteArray())
            assertEquals("\u001b[M !!", terminal.mouseClick(0f, 0f, 10, 20)?.decodeToString())
        }
    }

    @Test
    fun pastesSafelyAndBracketed() {
        GhosttyTerminal(80, 24).use { terminal ->
            assertEquals("ls -l", terminal.paste("ls -l", allowUnsafe = false)?.decodeToString())
            assertNull(terminal.paste("rm -rf x\n", allowUnsafe = false))
            assertEquals("rm -rf x\r", terminal.paste("rm -rf x\n", allowUnsafe = true)?.decodeToString())

            terminal.write("\u001b[?2004h".toByteArray())
            assertEquals(
                "\u001b[200~line\nnext\u001b[201~",
                terminal.paste("line\nnext", allowUnsafe = false)?.decodeToString(),
            )
        }
    }
}
