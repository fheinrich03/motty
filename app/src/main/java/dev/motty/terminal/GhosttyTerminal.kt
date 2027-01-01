package dev.motty.terminal

import dev.motty.theme.TerminalColors
import dev.motty.theme.Themes

/**
 * A libghostty-vt terminal. Thread-safe: the SSH reader, the GL render thread and the UI thread
 * all call in, and libghostty-vt itself is not thread-safe, so every call holds one lock.
 */
class GhosttyTerminal(cols: Int, rows: Int) : AutoCloseable {
    private val lock = Any()
    private var handle: Long = GhosttyNative.nativeCreate(cols, rows)

    /** The [Themes.terminalRevision] whose colours this terminal has, or -1 for none. */
    private var colorsRevision = -1

    init {
        check(handle != 0L) { "libghostty-vt failed to create a terminal" }
        syncThemeColors()
    }

    /** Sets the default colours and palette programs see, and draw with when a cell has no colour of its own. */
    fun setColors(colors: TerminalColors) = synchronized(lock) {
        if (handle != 0L) {
            GhosttyNative.nativeSetColors(handle, colors.background, colors.foreground, colors.cursor, colors.palette)
        }
    }

    /** Takes the running theme's colours if they changed since this terminal took them. */
    fun syncThemeColors() = synchronized(lock) {
        val revision = Themes.terminalRevision
        if (handle != 0L && revision != colorsRevision) {
            colorsRevision = revision
            setColors(Themes.terminalColors)
        }
    }

    /**
     * Feeds bytes from the host into the terminal. Returns bytes the terminal wants to send back
     * (answers to device status queries and similar), or null.
     */
    fun write(data: ByteArray, offset: Int = 0, length: Int = data.size): ByteArray? {
        synchronized(lock) {
            if (handle == 0L || length == 0) return null
            return GhosttyNative.nativeWrite(handle, data, offset, length)
        }
    }

    fun resize(cols: Int, rows: Int, cellWidthPx: Int, cellHeightPx: Int) = synchronized(lock) {
        if (handle != 0L) GhosttyNative.nativeResize(handle, cols, rows, cellWidthPx, cellHeightPx)
    }

    /** Scrolls the viewport by [deltaRows]; negative scrolls up into history. */
    fun scroll(deltaRows: Int) = synchronized(lock) {
        if (handle != 0L) GhosttyNative.nativeScroll(handle, deltaRows)
    }

    fun scrollToBottom() = synchronized(lock) {
        if (handle != 0L) GhosttyNative.nativeScrollToBottom(handle)
    }

    /** Encodes a key press for the host, following the terminal's current keyboard modes. */
    fun encodeKey(key: Int, mods: Int = 0, text: String? = null): ByteArray? {
        synchronized(lock) {
            if (handle == 0L) return null
            return GhosttyNative.nativeEncodeKey(handle, key, mods, text)
        }
    }

    fun snapshot(into: TerminalSnapshot) = synchronized(lock) {
        if (handle != 0L) into.fill(handle)
    }

    /** What the program put on the clipboard (OSC 52) since the last call, or null. */
    fun takeClipboard(): HostClipboard? {
        synchronized(lock) {
            if (handle == 0L) return null
            val dropped = GhosttyNative.nativeTakeClipboardDropped(handle)
            val text = GhosttyNative.nativeTakeClipboard(handle)
            return when {
                text != null -> HostClipboard.Text(text.decodeToString())
                dropped > 0 -> HostClipboard.TooLarge(dropped)
                else -> null
            }
        }
    }

    /** Selects the word under a visible cell. False if there is no word there. */
    fun selectWord(col: Int, row: Int): Boolean = synchronized(lock) {
        handle != 0L && GhosttyNative.nativeSelectWord(handle, col, row)
    }

    /**
     * Moves the selection's [SELECTION_START] or [SELECTION_END] to a visible cell. Returns which
     * end the moved one is now (they swap when it passes the other), or -1 without a selection.
     */
    fun moveSelection(which: Int, col: Int, row: Int): Int = synchronized(lock) {
        if (handle == 0L) -1 else GhosttyNative.nativeMoveSelection(handle, which, col, row)
    }

    /**
     * The selection's first and last cell as [startCol, startRow, endCol, endRow] in the visible
     * grid, or null without a selection. Rows are outside the grid when an end is scrolled away.
     */
    fun selectionBounds(): IntArray? = synchronized(lock) {
        val bounds = IntArray(4)
        if (handle != 0L && GhosttyNative.nativeSelectionBounds(handle, bounds)) bounds else null
    }

    fun clearSelection() = synchronized(lock) {
        if (handle != 0L) GhosttyNative.nativeClearSelection(handle)
    }

    /** The selected text as Ghostty copies it, or null without a selection. */
    fun selectionText(): String? = synchronized(lock) {
        if (handle == 0L) null else GhosttyNative.nativeSelectionText(handle)?.decodeToString()
    }

    /** Whether the program tracks the mouse, such as tmux with mouse on or vim with mouse=a. */
    fun mouseTracking(): Boolean = synchronized(lock) {
        handle != 0L && GhosttyNative.nativeMouseTracking(handle)
    }

    /**
     * Encodes mouse wheel clicks at a pixel position of the grid, up (towards older output) for
     * negative [steps]. Null if the program doesn't track the mouse.
     */
    fun mouseWheel(steps: Int, x: Float, y: Float, cellWidth: Int, cellHeight: Int): ByteArray? = synchronized(lock) {
        if (handle == 0L) null else GhosttyNative.nativeMouseWheel(handle, steps, x, y, cellWidth, cellHeight)
    }

    /**
     * Encodes a left click, press and release, at a pixel position of the grid. Null if the
     * program doesn't track the mouse.
     */
    fun mouseClick(x: Float, y: Float, cellWidth: Int, cellHeight: Int): ByteArray? = synchronized(lock) {
        if (handle == 0L) null else GhosttyNative.nativeMouseClick(handle, x, y, cellWidth, cellHeight)
    }

    /**
     * Encodes pasted text for the program (bracketed paste when it asked for it). Null if the text
     * could run commands, a line break without bracketed paste, and [allowUnsafe] is false.
     */
    fun paste(text: String, allowUnsafe: Boolean): ByteArray? = synchronized(lock) {
        if (handle == 0L) null else GhosttyNative.nativePaste(handle, text.toByteArray(), allowUnsafe)
    }

    override fun close() = synchronized(lock) {
        if (handle != 0L) {
            GhosttyNative.nativeDestroy(handle)
            handle = 0L
        }
    }

    companion object {
        val libraryVersion: String by lazy { GhosttyNative.nativeVersion() }

        const val SELECTION_START = 0
        const val SELECTION_END = 1
    }
}

/** Clipboard text a program set with OSC 52. */
sealed interface HostClipboard {
    class Text(val text: String) : HostClipboard

    /** Text over the size limit, dropped; [bytes] is its size. */
    class TooLarge(val bytes: Int) : HostClipboard
}
