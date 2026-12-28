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

    @JvmStatic external fun nativeSnapshot(handle: Long, buffer: ByteBuffer): Int
}
