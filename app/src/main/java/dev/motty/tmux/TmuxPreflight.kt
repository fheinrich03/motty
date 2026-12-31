package dev.motty.tmux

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

/** The tmux part of [dev.motty.session.MultiplexerPreflight]. */
object TmuxPreflight {
    private const val PATH_MARKER = "motty-tmux "

    // The session name comes last, so whatever it contains cannot shift the other fields.
    const val SCRIPT =
        "if t=\$(command -v tmux); then echo \"$PATH_MARKER\$t\"; " +
            "\"\$t\" -u ls -F \"#{session_activity} #{session_windows} #{session_attached} #{session_name}\" 2>/dev/null; " +
            "else echo motty-tmux-missing; fi;"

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
