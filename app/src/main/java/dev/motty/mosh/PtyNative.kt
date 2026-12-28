package dev.motty.mosh

import java.io.IOException

/** JNI bindings for `libmotty-pty.so` (`app/src/main/cpp/pty.c`). */
internal object PtyNative {
    init {
        System.loadLibrary("motty-pty")
    }

    /**
     * Runs [path] with [argv] and the environment [envp] (`NAME=value`) in a new pseudo terminal
     * of the given size. Returns the PTY master fd and the child's pid.
     */
    @Throws(IOException::class)
    external fun start(path: String, argv: Array<String>, envp: Array<String>, cols: Int, rows: Int, widthPx: Int, heightPx: Int): IntArray

    @Throws(IOException::class)
    external fun resize(fd: Int, cols: Int, rows: Int, widthPx: Int, heightPx: Int)

    /** Blocks until [pid] ends; returns its exit code, or 128 plus the signal that killed it. */
    external fun waitFor(pid: Int): Int

    external fun signal(pid: Int, signal: Int): Int
}
