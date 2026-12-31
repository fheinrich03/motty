package dev.motty.session

import dev.motty.herdr.HerdrInfo
import dev.motty.herdr.HerdrPreflight
import dev.motty.tmux.TmuxInfo
import dev.motty.tmux.TmuxPreflight
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.IOUtils
import java.util.concurrent.TimeUnit

/** What the host offers to attach: tmux and herdr, each with its path or null if missing. */
data class MultiplexerInfo(val tmux: TmuxInfo, val herdr: HerdrInfo)

/**
 * Checks over exec channels which multiplexers the host has and which sessions run, before the
 * interactive shell starts.
 */
object MultiplexerPreflight {
    private const val TIMEOUT_SECONDS = 8L

    /**
     * A non-interactive SSH command usually lacks Homebrew, Linuxbrew and Nix in PATH. Holds no
     * single quote or backslash, like every script here: they run as `sh -c '…'` under the user's
     * login shell, and fish reads `\'` and `\\` as escapes even inside single quotes.
     */
    const val SEARCH_PATH =
        "PATH=\"\$PATH:/opt/homebrew/bin:/usr/local/bin:/home/linuxbrew/.linuxbrew/bin:\$HOME/.nix-profile/bin:/run/current-system/sw/bin\";"

    // POSIX sh, so the user's login shell (bash, zsh, fish) does not matter.
    private const val SCRIPT = "$SEARCH_PATH ${TmuxPreflight.SCRIPT} " +
        "if h=\$(command -v herdr); then echo \"${HerdrPreflight.PATH_MARKER}\$h\"; \"\$h\" session list --json 2>/dev/null; " +
        "else echo ${HerdrPreflight.MISSING_MARKER}; fi; true"

    const val COMMAND = "sh -c '$SCRIPT'"

    /**
     * Runs the check on a connected client: tmux sessions and running herdr sessions, without
     * their workspaces. Blocks for at most a few seconds; throws on timeout.
     */
    fun run(client: SSHClient): MultiplexerInfo = parse(exec(client, COMMAND))

    /** Adds the workspaces of the running herdr sessions in [info], over a second exec channel. */
    fun withHerdrWorkspaces(client: SSHClient, info: MultiplexerInfo): MultiplexerInfo {
        val sessions = info.herdr.sessions
        if (info.herdr.herdrPath == null || sessions.isEmpty()) return info
        val output = exec(client, HerdrPreflight.workspacesCommand(sessions.map { it.name }))
        return info.copy(herdr = info.herdr.copy(sessions = HerdrPreflight.parseWorkspaces(output, sessions)))
    }

    /** Splits the output at the herdr marker; the tmux part comes first. */
    fun parse(output: String): MultiplexerInfo {
        val lines = output.lines()
        val herdrStart = lines.indexOfFirst { it.startsWith(HerdrPreflight.PATH_MARKER) || it == HerdrPreflight.MISSING_MARKER }
            .takeIf { it >= 0 } ?: lines.size
        return MultiplexerInfo(
            tmux = TmuxPreflight.parse(lines.take(herdrStart).joinToString("\n")),
            herdr = HerdrPreflight.parseSessions(lines.drop(herdrStart).joinToString("\n")),
        )
    }

    private fun exec(client: SSHClient, command: String): String = client.startSession().use { session ->
        val exec = session.exec(command)
        exec.join(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        IOUtils.readFully(exec.inputStream).toString(Charsets.UTF_8.name())
    }
}
