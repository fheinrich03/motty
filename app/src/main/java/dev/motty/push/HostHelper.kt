package dev.motty.push

import dev.motty.features.agents.HerdrPlace
import dev.motty.herdr.HerdrCommands
import dev.motty.tmux.TmuxCommands
import net.schmizz.sshj.SSHClient
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * One stored agent event, as printed by `motty-host events` (host/README.md). An agent in herdr
 * has [herdr] and an empty [tmuxSession].
 */
data class AgentEvent(
    val id: String,
    val time: String,
    val agent: String,
    val category: String,
    val project: String,
    val message: String,
    val tmuxSession: String,
    val herdr: HerdrPlace? = null,
) {
    companion object {
        fun fromJson(json: JSONObject) = AgentEvent(
            id = json.getString("id"),
            time = json.optString("time"),
            agent = json.optString("agent"),
            category = json.optString("category"),
            project = json.optString("project"),
            message = json.optString("message"),
            tmuxSession = json.optJSONObject("tmux")?.optString("session").orEmpty(),
            herdr = json.optJSONObject("herdr")?.let {
                HerdrPlace(it.optString("session"), it.optString("workspace"), it.optString("tab"), it.optString("pane"))
            }?.takeIf { HerdrCommands.isValidSession(it.session) && listOf(it.workspace, it.tab, it.pane).all(HerdrCommands::isValidId) },
        )
    }
}

/** What `motty-host pair --json` reports. */
data class PairResult(val helperPath: String, val lastEventId: String?)

class HelperMissingException : IOException("motty-host is not installed on this host (see host/README.md)")

/**
 * Runs motty-host on a host over an SSH exec channel. The helper is called by its absolute path
 * once known; before that it is looked up in the login PATH and the usual install directories,
 * because exec shells rarely have ~/.local/bin in PATH.
 */
object HostHelper {
    private const val TIMEOUT_SECONDS = 20L
    private const val NOT_FOUND = 127

    // POSIX sh, run as `sh -c '<script>' motty-host <args>`; it holds no single quotes so it can be
    // quoted for any login shell (bash, zsh, fish) as one argument.
    private const val FIND_AND_RUN =
        "for p in \"\$(command -v motty-host 2>/dev/null)\" \"\$HOME/.local/bin/motty-host\" \"\$HOME/bin/motty-host\" " +
            "\"\$HOME/go/bin/motty-host\" /opt/homebrew/bin/motty-host /usr/local/bin/motty-host; do " +
            "[ -n \"\$p\" ] && [ -x \"\$p\" ] && exec \"\$p\" \"\$@\"; done; echo motty-host not found >&2; exit $NOT_FOUND"

    fun command(helperPath: String?, args: List<String>): String {
        val quotedArgs = args.joinToString(" ") { quote(it) }
        return if (helperPath != null) {
            "${quote(helperPath)} $quotedArgs"
        } else {
            "sh -c ${quote(FIND_AND_RUN)} motty-host $quotedArgs"
        }
    }

    /** Quotes [value] as one word for sh, bash, zsh and fish (fish also escapes `\\` inside quotes). */
    fun quote(value: String): String = TmuxCommands.quote(value)

    /**
     * Runs motty-host with [args] and returns its stdout; throws with its stderr on failure.
     * [stdin], if given, is written to the helper and closed.
     */
    fun run(client: SSHClient, helperPath: String?, args: List<String>, stdin: ByteArray? = null): String {
        client.startSession().use { session ->
            val command = session.exec(command(helperPath, args))
            if (stdin != null) command.outputStream.use { it.write(stdin) }
            val stdout = command.inputStream.readBytes().decodeToString()
            val stderr = command.errorStream.readBytes().decodeToString()
            command.join(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val status = command.exitStatus
            if (status == NOT_FOUND) {
                // Moved since pairing: look it up again.
                if (helperPath != null) return run(client, null, args, stdin)
                throw HelperMissingException()
            }
            if (status != 0) throw IOException("motty-host ${args.first()} failed: ${stderr.trim().ifEmpty { "exit $status" }}")
            return stdout
        }
    }

    fun pair(client: SSHClient, endpoint: String, deviceName: String): PairResult {
        val json = JSONObject(run(client, null, listOf("pair", "--json", "--name", deviceName, endpoint)))
        return PairResult(
            helperPath = json.getString("bin"),
            lastEventId = json.optString("last_event").ifEmpty { null },
        )
    }

    fun unpair(client: SSHClient, helperPath: String?, endpoint: String) {
        run(client, helperPath, listOf("unpair", endpoint))
    }

    fun test(client: SSHClient, helperPath: String?) {
        run(client, helperPath, listOf("test"))
    }

    /** Events newer than [afterId] (all if null), oldest first. */
    fun events(client: SSHClient, helperPath: String?, afterId: String?): List<AgentEvent> {
        val args = mutableListOf("events", "--json", "--limit", "20")
        if (afterId != null) args += listOf("--after", afterId)
        val array = JSONObject(run(client, helperPath, args)).getJSONArray("events")
        return (0 until array.length()).map { AgentEvent.fromJson(array.getJSONObject(it)) }
    }
}
