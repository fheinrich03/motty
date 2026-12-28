package dev.motty.terminal

/**
 * A libghostty-vt terminal. Thread-safe: the SSH reader, the GL render thread and the UI thread
 * all call in, and libghostty-vt itself is not thread-safe, so every call holds one lock.
 */
class GhosttyTerminal(cols: Int, rows: Int) : AutoCloseable {
    private val lock = Any()
    private var handle: Long = GhosttyNative.nativeCreate(cols, rows)

    init {
        check(handle != 0L) { "libghostty-vt failed to create a terminal" }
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

    override fun close() = synchronized(lock) {
        if (handle != 0L) {
            GhosttyNative.nativeDestroy(handle)
            handle = 0L
        }
    }

    companion object {
        val libraryVersion: String by lazy { GhosttyNative.nativeVersion() }
    }
}
