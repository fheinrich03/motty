package dev.motty.terminal

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer

/**
 * The visible terminal grid as written by nativeSnapshot in motty_jni.c.
 * Keep the layout constants in sync with the SNAP_* and CELL_* defines there.
 */
class TerminalSnapshot {
    private var bytes: ByteBuffer = allocate(HEADER_INTS + 80 * 24 * CELL_INTS * 2)
    private var ints: IntBuffer = bytes.asIntBuffer()
    private var extras = HashMap<Int, String>()

    var cols = 0
        private set
    var rows = 0
        private set
    var defaultBackground = 0
        private set
    var defaultForeground = 0
        private set

    /** Explicit cursor color, or -1 to use the foreground. */
    var cursorColor = -1
        private set
    var cursorX = 0
        private set
    var cursorY = 0
        private set
    var cursorVisible = false
        private set
    var cursorStyle = CURSOR_BLOCK
        private set
    var viewportAtBottom = true
        private set

    /** Fills this snapshot from the terminal. Must be called with the terminal's lock held. */
    internal fun fill(handle: Long) {
        var written = GhosttyNative.nativeSnapshot(handle, bytes)
        if (written < 0) {
            // Room for the grid plus some grapheme extras.
            bytes = allocate(-written * 2)
            ints = bytes.asIntBuffer()
            written = GhosttyNative.nativeSnapshot(handle, bytes)
        }
        if (written <= 0) {
            cols = 0
            rows = 0
            return
        }
        cols = ints[0]
        rows = ints[1]
        defaultBackground = ints[2]
        defaultForeground = ints[3]
        cursorColor = ints[4]
        cursorX = ints[5]
        cursorY = ints[6]
        val cursorFlags = ints[7]
        cursorVisible = cursorFlags and 1 != 0
        cursorStyle = (cursorFlags shr 8) and 0xFF
        viewportAtBottom = ints[10] != 0
        readExtras(ints[8], ints[9])
    }

    private fun readExtras(start: Int, length: Int) {
        extras.clear()
        var i = start
        val end = start + length
        while (i + 1 < end) {
            val cell = ints[i]
            val count = ints[i + 1]
            val builder = StringBuilder()
            builder.appendCodePoint(codepoint(cell))
            for (k in 0 until count) builder.appendCodePoint(ints[i + 2 + k])
            extras[cell] = builder.toString()
            i += 2 + count
        }
    }

    private fun base(index: Int) = HEADER_INTS + index * CELL_INTS

    fun codepoint(index: Int): Int = ints[base(index)]

    fun foreground(index: Int): Int = ints[base(index) + 1]

    fun background(index: Int): Int = ints[base(index) + 2]

    fun flags(index: Int): Int = ints[base(index) + 3]

    /** The cell's full grapheme cluster if it has more than one codepoint, else null. */
    fun grapheme(index: Int): String? = extras[index]

    companion object {
        private const val HEADER_INTS = 16
        private const val CELL_INTS = 4

        const val FLAG_BOLD = 1 shl 0
        const val FLAG_ITALIC = 1 shl 1
        const val FLAG_FAINT = 1 shl 2
        const val FLAG_INVERSE = 1 shl 4
        const val FLAG_INVISIBLE = 1 shl 5
        const val FLAG_STRIKETHROUGH = 1 shl 6
        const val FLAG_OVERLINE = 1 shl 7
        const val UNDERLINE_SHIFT = 8
        const val UNDERLINE_MASK = 0x7
        const val FLAG_HAS_FG = 1 shl 11
        const val FLAG_HAS_BG = 1 shl 12
        const val WIDE_SHIFT = 13
        const val WIDE_MASK = 0x3
        const val FLAG_SELECTED = 1 shl 16

        const val WIDE_NARROW = 0
        const val WIDE_WIDE = 1
        const val WIDE_SPACER_TAIL = 2
        const val WIDE_SPACER_HEAD = 3

        // GhosttyCursorStyle
        const val CURSOR_BAR = 0
        const val CURSOR_BLOCK = 1
        const val CURSOR_UNDERLINE = 2
        const val CURSOR_BLOCK_HOLLOW = 3

        private fun allocate(ints: Int): ByteBuffer =
            ByteBuffer.allocateDirect(ints * Int.SIZE_BYTES).order(ByteOrder.nativeOrder())
    }
}
