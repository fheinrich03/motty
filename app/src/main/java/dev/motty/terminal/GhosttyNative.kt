package dev.motty.terminal

import java.nio.ByteBuffer

/**
 * JNI entry points into libmotty.so (app/src/main/cpp/motty_jni.c), which wraps libghostty-vt.
 * The natives are registered in JNI_OnLoad; keep the names and signatures in sync with
 * NATIVE_METHODS there. Use [GhosttyTerminal] instead of calling these directly.
 */
internal object GhosttyNative {
    init {
        System.loadLibrary("motty")
    }

    @JvmStatic external fun nativeVersion(): String

    @JvmStatic external fun nativeCreate(cols: Int, rows: Int): Long

    @JvmStatic external fun nativeDestroy(handle: Long)

    @JvmStatic external fun nativeWrite(handle: Long, data: ByteArray, offset: Int, length: Int): ByteArray?

    @JvmStatic external fun nativeResize(handle: Long, cols: Int, rows: Int, cellWidth: Int, cellHeight: Int)

    @JvmStatic external fun nativeScroll(handle: Long, deltaRows: Int)

    @JvmStatic external fun nativeScrollToBottom(handle: Long)

    @JvmStatic external fun nativeEncodeKey(handle: Long, key: Int, mods: Int, text: String?): ByteArray?

    /** Sets the default background, foreground and cursor colours (0xRRGGBB, cursor -1 for none) and the 256-colour palette. */
    @JvmStatic external fun nativeSetColors(handle: Long, background: Int, foreground: Int, cursor: Int, palette: IntArray)

    @JvmStatic external fun nativeSnapshot(handle: Long, buffer: ByteBuffer): Int

    @JvmStatic external fun nativeTakeClipboard(handle: Long): ByteArray?

    @JvmStatic external fun nativeTakeClipboardDropped(handle: Long): Int

    @JvmStatic external fun nativeSelectWord(handle: Long, x: Int, y: Int): Boolean

    @JvmStatic external fun nativeMoveSelection(handle: Long, which: Int, x: Int, y: Int): Int

    @JvmStatic external fun nativeSelectionBounds(handle: Long, out: IntArray): Boolean

    @JvmStatic external fun nativeClearSelection(handle: Long)

    @JvmStatic external fun nativeSelectionText(handle: Long): ByteArray?

    @JvmStatic external fun nativeMouseTracking(handle: Long): Boolean

    @JvmStatic external fun nativeMouseWheel(
        handle: Long,
        steps: Int,
        x: Float,
        y: Float,
        cellWidth: Int,
        cellHeight: Int,
    ): ByteArray?

    @JvmStatic external fun nativeMouseClick(handle: Long, x: Float, y: Float, cellWidth: Int, cellHeight: Int): ByteArray?

    @JvmStatic external fun nativePaste(handle: Long, text: ByteArray, allowUnsafe: Boolean): ByteArray?
}
