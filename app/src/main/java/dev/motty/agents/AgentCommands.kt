package dev.motty.agents

import dev.motty.features.agents.LiveRef
import dev.motty.push.HelperMissingException
import dev.motty.push.HostHelper
import dev.motty.session.SessionTarget
import net.schmizz.sshj.SSHClient
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A request motty-host turned down, with its reason (`"ok": false`). */
class RefusedException(message: String) : IOException(message)

/** The inbox's motty-host calls over an SSH exec channel (host/README.md). */
object AgentCommands {
    private const val TIMEOUT_SECONDS = 20L
    private const val NOT_FOUND = 127

    /** Every agent in the host's tmux sessions. */
    fun sessions(client: SSHClient, helperPath: String?): List<HostAgent> =
        HostAgents.parseSessions(HostHelper.run(client, helperPath, listOf("sessions", "--json")))

    /** The host's tmux and herdr sessions and the agents in them, from one `sessions --json`. */
    fun sessionsAndAgents(client: SSHClient, helperPath: String?): Pair<List<HostSession>, List<HostAgent>> {
        val report = HostHelper.run(client, helperPath, listOf("sessions", "--json"))
        return HostAgents.parseHostSessions(report) to HostAgents.parseSessions(report)
    }

    /** Hands allow or deny to the hook that waits on [requestId]. */
    fun answer(client: SSHClient, helperPath: String?, requestId: String, allow: Boolean) =
        checkReport(HostHelper.run(client, helperPath, listOf("answer", "--json", requestId, if (allow) "allow" else "deny")))

    /** Answers the permission prompt on the pane's screen; for prompts no hook waits on. */
    fun approveOnScreen(client: SSHClient, helperPath: String?, ref: LiveRef, allow: Boolean) {
        HostHelper.run(client, helperPath, listOf("approve") + paneArgs(ref) + (if (allow) "yes" else "no"))
    }

    /** Selects the agent's pane, so attaching its session shows it. */
    fun focus(client: SSHClient, helperPath: String?, pane: String) =
        checkReport(HostHelper.run(client, helperPath, listOf("focus", "--json", "--pane", pane)))

    /**
     * Focuses [target]'s pane, else its tab, else its workspace in its herdr session; herdr moves
     * every client attached to the session there.
     */
    fun focusHerdr(client: SSHClient, helperPath: String?, target: SessionTarget.Herdr) {
        val what = target.pane?.let { "--pane" to it } ?: target.tab?.let { "--tab" to it } ?: target.workspace?.let { "--workspace" to it } ?: return
        checkReport(HostHelper.run(client, helperPath, listOf("focus", "--json", "--herdr", target.name, what.first, what.second)))
    }

    /** Types [text] into the agent's pane and presses Enter (`motty-host send`, text on stdin). */
    fun send(client: SSHClient, helperPath: String?, ref: LiveRef, text: String) {
        runWithInput(client, helperPath, listOf("send") + paneArgs(ref), text)
    }

    /** The agent's pane for send and approve: a tmux pane id, or a herdr session and pane id. */
    private fun paneArgs(ref: LiveRef): List<String> =
        ref.herdr?.let { listOf("--herdr", it.session, "--pane", it.pane) } ?: listOf("--pane", ref.pane)

    private fun checkReport(output: String) {
        val report = JSONObject(output)
        if (!report.optBoolean("ok")) throw RefusedException(report.optString("error").ifEmpty { "motty-host refused" })
    }

    /** Like [HostHelper.run], with [input] on the command's stdin. */
    private fun runWithInput(client: SSHClient, helperPath: String?, args: List<String>, input: String): String {
        client.startSession().use { session ->
            val command = session.exec(HostHelper.command(helperPath, args))
            command.outputStream.use { it.write(input.toByteArray()) }
            val stdout = command.inputStream.readBytes().decodeToString()
            val stderr = command.errorStream.readBytes().decodeToString()
            command.join(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val status = command.exitStatus
            if (status == NOT_FOUND) {
                if (helperPath != null) return runWithInput(client, null, args, input)
                throw HelperMissingException()
            }
            if (status != 0) throw IOException(stderr.trim().removePrefix("motty-host:").trim().ifEmpty { "motty-host ${args.first()} failed (exit $status)" })
            return stdout
        }
    }
}
