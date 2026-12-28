package dev.motty.mosh

import net.schmizz.sshj.SSHClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Where and how mosh-client reaches the mosh-server that [MoshBootstrap] started. */
class MoshConnect(
    /** Numeric address of the host, as mosh-client takes no host names. */
    val ip: String,
    val port: Int,
    /** The session's AES key (22 characters of Base64). */
    val key: String,
)

open class MoshException(message: String) : IOException(message)

class MoshServerMissingException(message: String) : MoshException(message)

/**
 * Starts `mosh-server` over an SSH exec channel and reads its `MOSH CONNECT <port> <key>` line,
 * as the `mosh` wrapper script does. The SSH connection is no longer needed afterwards.
 */
object MoshBootstrap {
    private const val TIMEOUT_MS = 20_000L
    private const val MAX_OUTPUT = 8 * 1024
    private const val COMMAND_NOT_FOUND = 127
    private val SAFE_PATH = Regex("""[A-Za-z0-9_./~-]+""")
    private const val UNSAFE_CHARS = "\"\\\$`'\r\n"
    private val CONNECT = Regex("""^MOSH CONNECT (\d{1,5}) ([A-Za-z0-9/+]{22})\s*$""")

    // Non-interactive SSH sessions often lack the PATH entries of package managers.
    private const val EXTRA_PATH = "/usr/local/bin:/opt/homebrew/bin:/opt/local/bin:/home/linuxbrew/.linuxbrew/bin:" +
        "\$HOME/.nix-profile/bin:/nix/var/nix/profiles/default/bin:/run/current-system/sw/bin:/snap/bin"

    /**
     * The remote command. It runs under `sh` whatever the login shell is, and exits with 127 if
     * there is no mosh-server. [command] runs inside the session instead of the login shell, such
     * as `tmux new -A -s main`.
     *
     * The script is single-quoted for the login shell and contains no `'` or `\`, because fish
     * reads `\'` and `\\` inside single quotes as escapes. Each word of [command] is double-quoted
     * for `sh`, so it must not contain `"`, `\`, `$`, `` ` ``, `'` or line breaks.
     */
    fun remoteCommand(server: String = "mosh-server", command: List<String> = emptyList()): String {
        require(SAFE_PATH.matches(server)) { "Unsupported mosh-server path: $server" }
        command.forEach { word ->
            require(word.none { it in UNSAFE_CHARS }) { "Unsupported character in remote command: $word" }
        }
        val words = command.joinToString("") { " \"$it\"" }
        val run = "exec $server new -s -c 256 -l LANG=en_US.UTF-8" + if (command.isEmpty()) "" else " --$words"
        return "sh -c 'PATH=\"\$PATH:$EXTRA_PATH\"; export PATH; " +
            "command -v $server >/dev/null 2>&1 || exit $COMMAND_NOT_FOUND; $run'"
    }

    /** Parses mosh-server's output; null if it has no `MOSH CONNECT` line. */
    fun parseConnect(output: String): Pair<Int, String>? = output.lineSequence()
        .map { it.trimEnd('\r') }
        .firstNotNullOfOrNull { CONNECT.matchEntire(it) }
        ?.let { it.groupValues[1].toInt() to it.groupValues[2] }
        ?.takeIf { it.first in 1..65535 }

    /** Starts mosh-server on [client]'s host. Blocks; the caller still owns and closes [client]. */
    fun start(client: SSHClient, command: List<String> = emptyList(), server: String = "mosh-server"): MoshConnect {
        val ip = client.remoteAddress.hostAddress?.substringBefore('%')
            ?: throw MoshException("No numeric address for ${client.remoteHostname}")
        client.startSession().use { session ->
            val exec = session.exec(remoteCommand(server, command))
            val stdout = ByteArrayOutputStream()
            val stderr = ByteArrayOutputStream()
            val reader = Executors.newFixedThreadPool(2) { Thread(it, "motty-mosh-bootstrap").apply { isDaemon = true } }
            try {
                val errors = reader.submit(Callable { exec.errorStream.copyLimited(stderr) })
                val connect = reader.submit(Callable { readUntilConnect(exec.inputStream, stdout) })
                val result = try {
                    connect.get(TIMEOUT_MS, TimeUnit.MILLISECONDS)
                } catch (_: TimeoutException) {
                    throw MoshException("mosh-server did not answer within ${TIMEOUT_MS / 1000} s.${diagnostics(stdout, stderr)}")
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                }
                if (result != null) return MoshConnect(ip, result.first, result.second)

                runCatching { errors.get(2, TimeUnit.SECONDS) }
                runCatching { exec.join(2, TimeUnit.SECONDS) }
                if (exec.exitStatus == COMMAND_NOT_FOUND) {
                    throw MoshServerMissingException(
                        "mosh-server was not found on ${client.remoteHostname}. Install mosh there " +
                            "(apt install mosh, brew install mosh) or turn off \"Use Mosh\" for this host.",
                    )
                }
                val status = exec.exitStatus?.let { " (exit status $it)" }.orEmpty()
                throw MoshException("mosh-server did not start$status.${diagnostics(stdout, stderr)}")
            } finally {
                reader.shutdownNow()
            }
        }
    }

    private fun readUntilConnect(input: InputStream, sink: ByteArrayOutputStream): Pair<Int, String>? {
        val line = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte < 0) return null
            if (sink.size() < MAX_OUTPUT) sink.write(byte)
            if (byte != '\n'.code) {
                if (line.size() < MAX_OUTPUT) line.write(byte)
                continue
            }
            parseConnect(line.toString(Charsets.UTF_8.name()))?.let { return it }
            line.reset()
        }
    }

    private fun InputStream.copyLimited(sink: ByteArrayOutputStream) {
        val buffer = ByteArray(1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) return
            sink.write(buffer, 0, minOf(read, MAX_OUTPUT - sink.size()).coerceAtLeast(0))
        }
    }

    /** What mosh-server printed, without the key, for an error message. */
    private fun diagnostics(stdout: ByteArrayOutputStream, stderr: ByteArrayOutputStream): String {
        val text = (stdout.toString(Charsets.UTF_8.name()) + "\n" + stderr.toString(Charsets.UTF_8.name()))
            .lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.isNotBlank() && !it.startsWith("MOSH CONNECT") }
            .joinToString("\n")
        return if (text.isEmpty()) "" else "\n$text"
    }
}
