package dev.motty.herdr

import dev.motty.session.MultiplexerPreflight
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A herdr workspace, as `herdr workspace list` reports it. */
data class HerdrWorkspace(
    /** Public id such as `w1`, stable while the workspace lives. */
    val id: String,
    val label: String,
    /** The workspace herdr shows; a new client opens here. */
    val focused: Boolean,
    val tabs: Int,
    /** idle, working, blocked, done or unknown. */
    val agentStatus: String,
)

/** A running herdr session with its workspaces, empty if herdr did not list them. */
data class HerdrSession(val name: String, val workspaces: List<HerdrWorkspace>)

/** Where herdr lives on the host and its running sessions. */
data class HerdrInfo(val herdrPath: String?, val sessions: List<HerdrSession>)

/** Reads herdr's JSON output (herdr 0.9.5). */
object HerdrPreflight {
    const val PATH_MARKER = "motty-herdr "
    const val MISSING_MARKER = "motty-herdr-missing"
    private const val SESSION_MARKER = "motty-herdr-session "

    /**
     * Parses the herdr part of the preflight: the path marker, then `herdr session list --json`,
     * `{"sessions":[{"name":…,"running":…},…]}`. Returns the names of running sessions in herdr's
     * order (the default session first) and leaves their workspaces empty.
     */
    fun parseSessions(output: String): HerdrInfo {
        val lines = output.lines()
        val markerIndex = lines.indexOfFirst { it.startsWith(PATH_MARKER) }
        if (markerIndex < 0) return HerdrInfo(null, emptyList())
        val path = lines[markerIndex].removePrefix(PATH_MARKER).trim().takeIf { it.startsWith("/") }
            ?: return HerdrInfo(null, emptyList())
        val json = jsonObject(lines.drop(markerIndex + 1).joinToString("\n")) ?: return HerdrInfo(path, emptyList())
        val sessions = json.optJSONArray("sessions").objects()
            .filter { it.optBoolean("running") }
            .map { it.optString("name") }
            .filter(HerdrCommands::isValidSession)
            .map { HerdrSession(it, emptyList()) }
        return HerdrInfo(path, sessions)
    }

    /**
     * A POSIX sh script that prints `herdr workspace list` for each session. Names must be valid
     * herdr session names, which need no quoting in any shell; the script holds no single quote
     * or backslash, so it can be wrapped in single quotes for fish as well.
     */
    fun workspacesCommand(sessions: List<String>): String {
        require(sessions.isNotEmpty() && sessions.all(HerdrCommands::isValidSession))
        return "sh -c '${MultiplexerPreflight.SEARCH_PATH} h=\$(command -v herdr) || exit 0; " +
            "for n in ${sessions.joinToString(" ")}; do " +
            "echo \"$SESSION_MARKER\$n\"; \"\$h\" --session \"\$n\" workspace list 2>/dev/null; echo; done'"
    }

    /**
     * Parses [workspacesCommand]'s output, `{"result":{"workspaces":[…]}}` per session, into
     * [sessions] with their workspaces. A session whose list failed keeps no workspaces.
     */
    fun parseWorkspaces(output: String, sessions: List<HerdrSession>): List<HerdrSession> {
        val blocks = mutableMapOf<String, StringBuilder>()
        var current: StringBuilder? = null
        for (line in output.lineSequence()) {
            if (line.startsWith(SESSION_MARKER)) {
                current = StringBuilder().also { blocks[line.removePrefix(SESSION_MARKER).trim()] = it }
            } else {
                current?.append(line)?.append('\n')
            }
        }
        return sessions.map { session ->
            val json = blocks[session.name]?.let { jsonObject(it.toString()) } ?: return@map session
            val workspaces = json.optJSONObject("result")?.optJSONArray("workspaces").objects().mapNotNull(::workspace)
            session.copy(workspaces = workspaces)
        }
    }

    private fun workspace(json: JSONObject): HerdrWorkspace? {
        val id = json.optString("workspace_id").takeIf(HerdrCommands::isValidId) ?: return null
        return HerdrWorkspace(
            id = id,
            label = json.optString("label").ifBlank { id },
            focused = json.optBoolean("focused"),
            tabs = json.optInt("tab_count", 1),
            agentStatus = json.optString("agent_status"),
        )
    }

    private fun jsonObject(text: String): JSONObject? {
        val start = text.indexOf('{')
        if (start < 0) return null
        return try {
            JSONObject(text.substring(start))
        } catch (_: JSONException) {
            null
        }
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
