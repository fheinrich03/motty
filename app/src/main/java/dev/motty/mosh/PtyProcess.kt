package dev.motty.mosh

import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A child process in a pseudo terminal. A watcher thread reaps the child; after that it is never
 * signalled again, so a reused pid cannot be hit.
 */
class PtyProcess private constructor(fd: Int, private val pid: Int) {
    private val master = ParcelFileDescriptor.adoptFd(fd)
    private val output = FileOutputStream(master.fileDescriptor)
    private val ended = CountDownLatch(1)
    private var running = true

    @Volatile
    private var terminating = false

    @Volatile
    var exitCode: Int? = null
        private set

    /**
     * Output of the child. Once the child has ended, reading the PTY master fails with EIO; that
     * is the normal end of the stream, so it reads as end of file. If something other than
     * [terminate] killed the child, such as Android's process limits, it fails with an
     * [IOException] instead, so the session counts as dropped rather than closed.
     */
    val input: InputStream = object : InputStream() {
        private val stream = FileInputStream(master.fileDescriptor)

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int = try {
            stream.read(b, off, len)
        } catch (_: IOException) {
            endOfOutput()
        }
    }

    private fun endOfOutput(): Int {
        ended.await(EXIT_WAIT_MS, TimeUnit.MILLISECONDS)
        val code = exitCode
        if (!terminating && code != null && code > SIGNAL_EXIT) throw IOException("process killed by signal ${code - SIGNAL_EXIT}")
        return -1
    }

    init {
        Thread({
            val code = PtyNative.waitFor(pid)
            synchronized(this) {
                running = false
                exitCode = code
            }
            ended.countDown()
        }, "motty-pty-wait").apply {
            isDaemon = true
            start()
        }
    }

    fun write(bytes: ByteArray) {
        output.write(bytes)
    }

    fun resize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) {
        if (cols > 0 && rows > 0) PtyNative.resize(master.fd, cols, rows, widthPx, heightPx)
    }

    /** Waits up to [timeoutMs] for the child to end. */
    fun awaitExit(timeoutMs: Long): Int? {
        ended.await(timeoutMs, TimeUnit.MILLISECONDS)
        return exitCode
    }

    @Synchronized
    fun signal(signal: Int) {
        if (running) PtyNative.signal(pid, signal)
    }

    /**
     * Asks the child to end (SIGTERM, after SIGCONT in case it is stopped) and kills it if it is
     * still running after [graceMs]. Readers see end of file once it is gone; the fd is closed then.
     */
    fun terminate(graceMs: Long = DEFAULT_GRACE_MS) {
        terminating = true
        signal(SIGCONT)
        signal(SIGTERM)
        Thread({
            if (!ended.await(graceMs, TimeUnit.MILLISECONDS)) signal(SIGKILL)
            ended.await()
            try {
                master.close()
            } catch (_: IOException) {
                // Already closed.
            }
        }, "motty-pty-close").apply {
            isDaemon = true
            start()
        }
    }

    companion object {
        private const val SIGKILL = 9
        private const val SIGTERM = 15
        private const val SIGCONT = 18
        private const val DEFAULT_GRACE_MS = 5_000L
        private const val EXIT_WAIT_MS = 1_000L

        /** [PtyNative.waitFor] reports a death by signal as 128 plus the signal. */
        private const val SIGNAL_EXIT = 128

        /** Starts [path] in a new PTY. [env] is the child's whole environment. */
        fun start(path: String, args: List<String>, env: Map<String, String>, cols: Int, rows: Int): PtyProcess {
            val envp = env.map { (name, value) -> "$name=$value" }.toTypedArray()
            val (fd, pid) = PtyNative.start(path, args.toTypedArray(), envp, cols, rows, 0, 0)
            return PtyProcess(fd, pid)
        }
    }
}
