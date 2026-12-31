package dev.motty.terminal

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** A byte stream to a remote shell, such as an SSH channel with a PTY. */
interface TerminalTransport {
    val input: InputStream

    fun write(bytes: ByteArray)

    fun resize(cols: Int, rows: Int, widthPx: Int, heightPx: Int)

    fun close()
}

/**
 * One terminal: a [GhosttyTerminal] plus the transport it talks to. Output from the host is fed
 * into the terminal on a reader thread; input goes out on a writer thread, so no network call
 * ever runs on the UI or GL thread.
 */
class TerminalSession : AutoCloseable {
    val terminal = GhosttyTerminal(DEFAULT_COLS, DEFAULT_ROWS)

    /** Called from any thread when the screen content changed. */
    @Volatile
    var onScreenChanged: (() -> Unit)? = null

    /** Called on the reader thread when the program sets the clipboard (OSC 52). */
    @Volatile
    var onHostClipboard: ((HostClipboard) -> Unit)? = null

    /** One-shot modifiers latched from the extra-keys row; they apply to the next key. */
    var ctrlLatched by mutableStateOf(false)
    var altLatched by mutableStateOf(false)

    var cols = DEFAULT_COLS
        private set
    var rows = DEFAULT_ROWS
        private set
    private var cellWidth = 0
    private var cellHeight = 0
    private var wheelRows = 0

    /** Rows the program scrolls per mouse wheel click: tmux 5, herdr and vim 3. Main thread. */
    var rowsPerWheelStep = ROWS_PER_WHEEL_STEP

    @Volatile
    private var transport: TerminalTransport? = null
    private val writer: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "motty-writer") }
    private var reader: Thread? = null

    /** Shows local text, such as connection status, as if the host had sent it. */
    fun printLocal(text: String) {
        terminal.write(text.replace("\n", "\r\n").toByteArray())
        onScreenChanged?.invoke()
    }

    /** Starts exchanging bytes with [transport]. [onClosed] runs on the reader thread at the end. */
    fun attach(transport: TerminalTransport, onClosed: (IOException?) -> Unit) {
        this.transport = transport
        if (cellWidth > 0) writer.execute { transport.resize(cols, rows, cols * cellWidth, rows * cellHeight) }
        reader = Thread({ readLoop(transport, onClosed) }, "motty-reader").apply { start() }
    }

    private fun readLoop(transport: TerminalTransport, onClosed: (IOException?) -> Unit) {
        val buffer = ByteArray(BUFFER_SIZE)
        var error: IOException? = null
        try {
            while (true) {
                val read = transport.input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                terminal.write(buffer, 0, read)?.let { reply -> send(reply) }
                terminal.takeClipboard()?.let { clipboard -> onHostClipboard?.invoke(clipboard) }
                onScreenChanged?.invoke()
            }
        } catch (e: IOException) {
            if (this.transport != null) error = e
        }
        // The host ended the shell or the connection broke: release the connection too.
        if (this.transport === transport) {
            this.transport = null
            writer.execute { transport.close() }
        }
        onClosed(error)
    }

    /** Sends raw bytes to the host. */
    fun send(bytes: ByteArray) {
        val target = transport ?: return
        writer.execute {
            try {
                target.write(bytes)
            } catch (_: IOException) {
                // The reader notices the broken connection and reports it.
            }
        }
    }

    /** Types text from the soft keyboard or a hardware key, applying [extraMods] and, unless off, latched modifiers. */
    fun typeText(text: String, extraMods: Int = 0, applyLatched: Boolean = true) {
        var i = 0
        val plain = StringBuilder()
        while (i < text.length) {
            val codepoint = text.codePointAt(i)
            i += Character.charCount(codepoint)
            val mods = if (applyLatched) extraMods or consumeLatchedMods() else extraMods
            if (mods == 0 && codepoint != '\n'.code && codepoint != '\r'.code) {
                plain.appendCodePoint(codepoint)
                continue
            }
            flushPlain(plain)
            typeCodepoint(codepoint, mods)
        }
        flushPlain(plain)
    }

    private fun flushPlain(plain: StringBuilder) {
        if (plain.isEmpty()) return
        input(plain.toString().toByteArray())
        plain.setLength(0)
    }

    private fun typeCodepoint(codepoint: Int, mods: Int) {
        if (codepoint == '\n'.code || codepoint == '\r'.code) {
            sendKey(TerminalKey.ENTER, mods, applyLatched = false)
            return
        }
        val char = if (Character.isBmpCodePoint(codepoint)) codepoint.toChar() else null
        val key = char?.let { TerminalKey.forChar(it) }
        val text = String(Character.toChars(codepoint))
        if (key != null && char != null) {
            val shift = if (char.isUpperCase()) TerminalMods.SHIFT else 0
            terminal.encodeKey(key, mods or shift, text.lowercase())?.let { input(it) }
            return
        }
        val control = if (mods and TerminalMods.CTRL != 0) char?.let { controlCode(it) } else null
        val bytes = if (control != null) byteArrayOf(control.toByte()) else text.toByteArray()
        input(if (mods and TerminalMods.ALT != 0) byteArrayOf(ESC) + bytes else bytes)
    }

    /** Sends a special key, such as an arrow, with the given and the latched modifiers. */
    fun sendKey(key: Int, mods: Int = 0, applyLatched: Boolean = true) {
        val allMods = if (applyLatched) mods or consumeLatchedMods() else mods
        terminal.encodeKey(key, allMods)?.let { input(it) }
    }

    /**
     * Pastes text the way the program expects it (bracketed paste if it asked for it). Returns
     * false without sending anything if the text could run commands, a line break without
     * bracketed paste, unless [allowUnsafe].
     */
    fun paste(text: String, allowUnsafe: Boolean = false): Boolean {
        val bytes = terminal.paste(text, allowUnsafe) ?: return false
        if (bytes.isNotEmpty()) input(bytes)
        return true
    }

    private fun input(bytes: ByteArray) {
        terminal.clearSelection()
        terminal.scrollToBottom()
        send(bytes)
        onScreenChanged?.invoke()
    }

    private fun consumeLatchedMods(): Int {
        var mods = 0
        if (ctrlLatched) mods = mods or TerminalMods.CTRL
        if (altLatched) mods = mods or TerminalMods.ALT
        ctrlLatched = false
        altLatched = false
        return mods
    }

    fun resize(cols: Int, rows: Int, cellWidth: Int, cellHeight: Int) {
        if (cols == this.cols && rows == this.rows && cellWidth == this.cellWidth && cellHeight == this.cellHeight) return
        this.cols = cols
        this.rows = rows
        this.cellWidth = cellWidth
        this.cellHeight = cellHeight
        terminal.resize(cols, rows, cellWidth, cellHeight)
        transport?.let { t ->
            writer.execute {
                try {
                    t.resize(cols, rows, cols * cellWidth, rows * cellHeight)
                } catch (_: Exception) {
                    // The reader notices the broken connection and reports it.
                }
            }
        }
        onScreenChanged?.invoke()
    }

    fun scroll(deltaRows: Int) {
        terminal.scroll(deltaRows)
        onScreenChanged?.invoke()
    }

    /**
     * A vertical swipe over [deltaRows] rows at pixel ([x], [y]) of the grid, positive towards
     * newer output. Scrolls the scrollback, or sends mouse wheel events when the program tracks
     * the mouse (tmux with mouse on, vim with mouse=a). Without mouse tracking the alternate
     * screen (tmux, less) doesn't scroll: arrow keys, as xterm's alternate scroll mode sends,
     * would page through the shell's or the agent's input history.
     */
    fun swipe(deltaRows: Int, x: Float, y: Float) {
        if (!terminal.mouseTracking()) return scroll(deltaRows)
        wheelRows += deltaRows
        val steps = wheelRows / rowsPerWheelStep
        wheelRows -= steps * rowsPerWheelStep
        if (steps != 0) terminal.mouseWheel(steps, x, y, cellWidth, cellHeight)?.let { send(it) }
    }

    /**
     * A tap at pixel ([x], [y]) of the grid: a left click when the program tracks the mouse
     * (herdr, tmux with mouse on, vim with mouse=a). False, sending nothing, otherwise.
     */
    fun tap(x: Float, y: Float): Boolean {
        val click = terminal.mouseClick(x, y, cellWidth, cellHeight) ?: return false
        send(click)
        return true
    }

    /** Closes the transport; the session stays readable until [close]. */
    fun disconnect() {
        val t = transport ?: return
        transport = null
        writer.execute { t.close() }
    }

    override fun close() {
        disconnect()
        writer.shutdown()
        reader?.join(JOIN_TIMEOUT_MS)
        terminal.close()
    }

    companion object {
        const val DEFAULT_COLS = 80
        const val DEFAULT_ROWS = 24
        private const val BUFFER_SIZE = 16 * 1024
        private const val JOIN_TIMEOUT_MS = 2000L
        private const val ESC: Byte = 0x1b
        const val ROWS_PER_WHEEL_STEP = 3
        const val TMUX_ROWS_PER_WHEEL_STEP = 5

        /** The C0 control code for Ctrl plus a non-letter, or null. */
        private fun controlCode(c: Char): Int? = when (c) {
            '@', ' ' -> 0
            '[' -> 27
            '\\' -> 28
            ']' -> 29
            '^', '~' -> 30
            '_', '/' -> 31
            '?' -> 127
            else -> null
        }
    }
}
