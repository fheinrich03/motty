package dev.motty.tmux

import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.IOUtils
import java.util.concurrent.TimeUnit

/** A tmux session on the host, as `tmux ls` reports it. */
data class TmuxSession(
    val name: String,
    val windows: Int,
    /** Number of clients attached right now. */
    val attached: Int,
    /** Last activity, in seconds since the epoch. */
    val lastActivity: Long,
)

/** The result of the tmux check: where tmux lives on the host and its sessions, newest first. */
data class TmuxInfo(val tmuxPath: String?, val sessions: List<TmuxSession>)

/**
 * Checks over an exec channel whether the host has tmux and which sessions run, before the
 * interactive shell starts.
 */
object TmuxPreflight {
    private const val TIMEOUT_SECONDS = 8L
    private const val PATH_MARKER = "motty-tmux "

    // POSIX sh, so the user's login shell (bash, zsh, fish) does not matter, and free of single
    // quotes and backslashes, so wrapping it in single quotes needs no escaping. A non-interactive
    // SSH command usually lacks Homebrew, Linuxbrew and Nix in PATH, hence the extra entries. The
    // session name comes last, so whatever it contains cannot shift the other fields.
    private const val SCRIPT =
        "PATH=\"\$PATH:/opt/homebrew/bin:/usr/local/bin:/home/linuxbrew/.linuxbrew/bin:\$HOME/.nix-profile/bin:/run/current-system/sw/bin\"; " +
            "t=\$(command -v tmux) || { echo motty-tmux-missing; exit 0; }; " +
            "echo \"$PATH_MARKER\$t\"; " +
            "\"\$t\" -u ls -F \"#{session_activity} #{session_windows} #{session_attached} #{session_name}\" 2>/dev/null || true"

    const val COMMAND = "sh -c '$SCRIPT'"

    /** Runs the check on a connected client. Blocks for at most a few seconds; throws on timeout. */
    fun run(client: SSHClient): TmuxInfo = client.startSession().use { session ->
        val command = session.exec(COMMAND)
        command.join(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        parse(IOUtils.readFully(command.inputStream).toString(Charsets.UTF_8.name()))
    }

    /** Parses the script's output. Lines before the marker, such as login banners, are skipped. */
    fun parse(output: String): TmuxInfo {
        var path: String? = null
        val sessions = mutableListOf<TmuxSession>()
        for (line in output.lineSequence()) {
            if (line.startsWith(PATH_MARKER)) {
                path = line.removePrefix(PATH_MARKER).trim().takeIf { it.startsWith("/") }
                continue
            }
            if (path == null) continue
            val fields = line.split(' ', limit = 4)
            if (fields.size < 4 || fields[3].isEmpty()) continue
            val activity = fields[0].toLongOrNull() ?: continue
            val windows = fields[1].toIntOrNull() ?: continue
            val attached = fields[2].toIntOrNull() ?: continue
            sessions += TmuxSession(fields[3], windows, attached, activity)
        }
        return TmuxInfo(path, sessions.sortedByDescending { it.lastActivity })
    }
}
