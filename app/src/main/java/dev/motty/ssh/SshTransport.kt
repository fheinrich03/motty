package dev.motty.ssh

import dev.motty.terminal.TerminalTransport
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.PTYMode
import net.schmizz.sshj.connection.channel.direct.Session
import java.io.InputStream

/** An interactive shell over SSH with a PTY. Closing it also closes the SSH connection. */
class SshTransport private constructor(
    private val client: SSHClient,
    private val session: Session,
    private val shell: Session.Shell,
) : TerminalTransport {
    override val input: InputStream get() = shell.inputStream

    override fun write(bytes: ByteArray) {
        shell.outputStream.write(bytes)
        shell.outputStream.flush()
    }

    override fun resize(cols: Int, rows: Int, widthPx: Int, heightPx: Int) =
        shell.changeWindowDimensions(cols, rows, widthPx, heightPx)

    override fun close() {
        try {
            session.close()
        } catch (_: Exception) {
            // Closing the connection below ends the session anyway.
        }
        client.disconnectQuietly()
    }

    companion object {
        private const val TERM = "xterm-256color"

        /** Starts a shell with a PTY on a connected client from [SshConnector]. Blocks. */
        fun start(client: SSHClient, cols: Int, rows: Int): SshTransport {
            try {
                val session = client.startSession()
                session.allocatePTY(TERM, cols, rows, 0, 0, emptyMap<PTYMode, Int>())
                return SshTransport(client, session, session.startShell())
            } catch (e: Exception) {
                client.disconnectQuietly()
                throw e
            }
        }
    }
}
