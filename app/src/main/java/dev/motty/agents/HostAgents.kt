package dev.motty.agents

import dev.motty.data.Host
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.agents.HerdrPane
import dev.motty.features.agents.HerdrPlace
import dev.motty.features.agents.HerdrSpace
import dev.motty.features.agents.HerdrTab
import dev.motty.features.agents.LiveRef
import dev.motty.herdr.HerdrCommands
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant

/**
 * One agent as `motty-host sessions --json` reports it (host/README.md). For an agent in herdr
 * [tmuxSession] is empty and [herdr] says where it runs; [window] and [pane] are then herdr's ids.
 */
data class HostAgent(
    val agent: String,
    val status: String,
    val agentSession: String?,
    val tmuxSession: String,
    val window: String,
    val pane: String,
    val herdr: HerdrPlace? = null,
    val cwd: String?,
    val message: String,
    val updated: Instant?,
    val title: String?,
    val model: String?,
    val prompt: String?,
    val lastReply: String?,
    val approval: PendingApproval?,
)

/** A tmux session, or a herdr session with its [workspaces], as `sessions --json` lists it. */
data class HostSession(val name: String, val multiplexer: String, val workspaces: List<HerdrSpace> = emptyList())

/** A tool call waiting for the user; [answerable] while a motty-host hook waits for the phone. */
data class PendingApproval(val id: String, val tool: String, val detail: String, val answerable: Boolean)

object HostAgents {
    /** A finished agent moves from Done to Idle after this long. */
    val IDLE_AFTER: Duration = Duration.ofHours(1)

    fun parseSessions(text: String): List<HostAgent> = buildList {
        for (session in sessionObjects(text)) {
            val name = session.getString("name")
            val herdr = isHerdr(session)
            if (herdr && !HerdrCommands.isValidSession(name)) continue
            for (agent in session.optJSONArray("agents").objects()) {
                if (herdr) {
                    val place = HerdrPlace(name, agent.optString("workspace"), agent.optString("window"), agent.optString("pane"))
                    if (listOf(place.workspace, place.tab, place.pane).all(HerdrCommands::isValidId)) add(parseAgent("", agent, place))
                } else {
                    add(parseAgent(name, agent, null))
                }
            }
        }
    }

    /**
     * Every session the report lists, with or without agents: tmux sessions, and herdr sessions
     * with their workspace tree. A host from before herdr support names no multiplexer: tmux.
     */
    fun parseHostSessions(text: String): List<HostSession> = sessionObjects(text).mapNotNull { session ->
        val name = session.getString("name")
        if (!isHerdr(session)) return@mapNotNull HostSession(name, "tmux")
        if (!HerdrCommands.isValidSession(name)) return@mapNotNull null
        HostSession(name, "herdr", session.optJSONArray("workspaces").objects().mapNotNull(::herdrSpace))
    }

    private fun sessionObjects(text: String): List<JSONObject> = JSONObject(text).optJSONArray("sessions").objects()

    private fun isHerdr(session: JSONObject) = session.optString("multiplexer") == "herdr"

    private fun herdrSpace(json: JSONObject): HerdrSpace? {
        val id = json.optString("id").takeIf(HerdrCommands::isValidId) ?: return null
        val tabs = json.optJSONArray("tabs").objects().mapNotNull { tab ->
            val tabId = tab.optString("id").takeIf(HerdrCommands::isValidId) ?: return@mapNotNull null
            val panes = tab.optJSONArray("panes").objects().mapNotNull { pane ->
                val paneId = pane.optString("id").takeIf(HerdrCommands::isValidId) ?: return@mapNotNull null
                HerdrPane(paneId, pane.optString("label"), pane.optBoolean("focused"), pane.optText("agent"))
            }
            HerdrTab(tabId, tab.optString("label").ifEmpty { tabId }, tab.optBoolean("active"), panes)
        }
        return HerdrSpace(id, json.optString("label").ifEmpty { id }, json.optBoolean("focused"), tabs)
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun parseAgent(tmuxSession: String, json: JSONObject, herdr: HerdrPlace?) = HostAgent(
        agent = json.optString("agent"),
        status = json.optString("status"),
        agentSession = json.optText("agent_session"),
        tmuxSession = tmuxSession,
        window = json.optString("window"),
        pane = json.optString("pane"),
        herdr = herdr,
        cwd = json.optText("cwd"),
        message = json.optString("message"),
        updated = json.optText("updated")?.let { runCatching { Instant.parse(it) }.getOrNull() },
        title = json.optText("title"),
        model = json.optText("model"),
        prompt = json.optText("prompt"),
        lastReply = json.optText("last_reply"),
        approval = json.optJSONObject("approval")?.let {
            PendingApproval(it.optString("id"), it.optString("tool"), it.optString("detail"), it.optBoolean("answerable"))
        },
    )

    private fun JSONObject.optText(key: String): String? = if (has(key) && !isNull(key)) optString(key).ifEmpty { null } else null

    /** The inbox id of an agent: host and tmux pane, which stay put while the agent runs. */
    fun agentId(hostId: String, pane: String) = "live:$hostId:$pane"

    /** herdr's pane ids are unique only within one session. */
    fun agentId(hostId: String, herdr: HerdrPlace) = "live:$hostId:herdr:${herdr.session}:${herdr.pane}"

    fun isLive(agentId: String) = agentId.startsWith("live:")

    /**
     * The inbox row for [agent] on [host]. Needs you: an approval or a question; Working; Done for
     * an hour after it finished, then Idle; Idle also for a started agent without a task.
     */
    fun toAgent(host: Host, agent: HostAgent, now: Instant): Agent {
        val project = agent.cwd?.trimEnd('/')?.substringAfterLast('/')?.ifEmpty { null } ?: agent.herdr?.session ?: agent.tmuxSession
        val age = agent.updated?.let { Duration.between(it, now) } ?: Duration.ZERO
        val state = when (agent.status) {
            "waiting_approval", "waiting_input" -> AgentState.NEEDS_YOU
            "working" -> AgentState.WORKING
            "done" -> if (age > IDLE_AFTER) AgentState.IDLE else AgentState.DONE
            else -> AgentState.IDLE
        }
        val ask = when (agent.status) {
            "waiting_approval" -> {
                val approval = agent.approval
                Ask.Approval(
                    action = approval?.tool?.ifEmpty { null } ?: "Permission",
                    command = approval?.detail?.ifEmpty { null } ?: agent.message.ifEmpty { "Wants your permission" },
                    // Claude Code's dialog in tmux can also be answered on its screen (motty-host approve).
                    answerable = approval?.answerable == true || agent.agent == "claude" && agent.herdr == null,
                )
            }
            "waiting_input" -> Ask.Question(agent.message.ifEmpty { "Waiting for your answer" }, emptyList())
            else -> null
        }
        return Agent(
            id = agent.herdr?.let { agentId(host.id, it) } ?: agentId(host.id, agent.pane),
            kind = kindOf(agent.agent),
            title = agent.title ?: agent.prompt ?: project,
            detail = agent.message,
            host = host.label,
            project = project,
            branch = "",
            model = agent.model?.removePrefix("claude-").orEmpty(),
            context = 0,
            state = state,
            ask = ask,
            minutesAgo = age.toMinutes().toInt().coerceAtLeast(0),
            lastReply = agent.lastReply.orEmpty(),
            live = LiveRef(
                hostId = host.id,
                tmuxSession = agent.tmuxSession,
                window = agent.window,
                pane = agent.pane,
                sessionId = agent.agentSession,
                cwd = agent.cwd,
                requestId = agent.approval?.takeIf { it.answerable }?.id,
                herdr = agent.herdr,
            ),
        )
    }

    private fun kindOf(agent: String) = when (agent) {
        "codex" -> AgentKind.CODEX
        "opencode" -> AgentKind.OPENCODE
        else -> AgentKind.CLAUDE
    }
}
