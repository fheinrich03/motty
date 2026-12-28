package dev.motty.mosh

import android.content.Context
import dev.motty.ssh.disconnectQuietly
import dev.motty.terminal.TerminalTransport
import net.schmizz.sshj.SSHClient
import java.io.File
import java.io.InputStream

/**
 * A terminal over Mosh: mosh-client runs as a child process in a PTY and talks UDP to the
 * mosh-server that [MoshBootstrap] started over SSH. The terminal sees mosh-client's screen output.
 */
class MoshTransport private constructor(private val process: PtyProcess) : TerminalTransport {
    override val input: InputStream get() = process.input

    override fun write(bytes: ByteArray) = process.write(bytes)

    override fun resize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) = process.resize(cols, rows, widthPx, heightPx)

    override fun close() = process.terminate()

    companion object {
        /** mosh-client, packaged as a native library so Android installs it executable. */
        private const val CLIENT_LIBRARY = "libmosh-client.so"
        private const val TERMINFO_ASSET = "mosh/terminfo"
        private const val TERM = "xterm-256color"
        private const val LOCALE = "en_US.UTF-8"

        fun clientPath(context: Context): String = File(context.applicationInfo.nativeLibraryDir, CLIENT_LIBRARY).path

        /**
         * Starts mosh-server over [client], closes the SSH connection and connects mosh-client.
         * [command] runs on the host instead of the login shell. Blocks; call off the main thread.
         */
        fun start(context: Context, client: SSHClient, cols: Int, rows: Int, command: List<String> = emptyList()): MoshTransport {
            val server = try {
                MoshBootstrap.start(client, command)
            } finally {
                client.disconnectQuietly()
            }
            return connect(context, server, cols, rows)
        }

        /** Runs mosh-client for a mosh-server that is already waiting. */
        fun connect(context: Context, connect: MoshConnect, cols: Int, rows: Int): MoshTransport {
            val env = mapOf(
                "MOSH_KEY" to connect.key,
                "TERM" to TERM,
                "TERMINFO" to installTerminfo(context).path,
                "LANG" to LOCALE,
                "LC_ALL" to LOCALE,
                // motty has its own session controls, so mosh's Ctrl-^ escape menu stays off.
                "MOSH_ESCAPE_KEY" to "",
                "MOSH_TITLE_NOPREFIX" to "1",
                "HOME" to context.filesDir.path,
                "PATH" to "/system/bin",
            )
            val args = listOf("mosh-client", connect.ip, connect.port.toString())
            return MoshTransport(PtyProcess.start(clientPath(context), args, env, cols, rows))
        }

        /** Copies the bundled terminfo database to app storage; mosh-client reads it from a directory. */
        @Synchronized
        fun installTerminfo(context: Context): File {
            val target = File(context.noBackupFilesDir, TERMINFO_ASSET)
            copyAssets(context, TERMINFO_ASSET, target)
            return target
        }

        private fun copyAssets(context: Context, asset: String, target: File) {
            val children = context.assets.list(asset).orEmpty()
            if (children.isEmpty()) {
                val bytes = context.assets.open(asset).use { it.readBytes() }
                if (target.isFile && target.readBytes().contentEquals(bytes)) return
                target.parentFile?.mkdirs()
                val temp = File(target.path + ".tmp")
                temp.writeBytes(bytes)
                check(temp.renameTo(target)) { "Cannot install $target" }
                return
            }
            children.forEach { copyAssets(context, "$asset/$it", File(target, it)) }
        }
    }
}
