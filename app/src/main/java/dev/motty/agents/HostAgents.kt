package dev.motty.agents

import dev.motty.data.Host
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.agents.LiveRef
import org.json.JSONObject
import java.time.Duration
import java.time.Instant

/** One agent as `motty-host sessions --json` reports it (host/README.md). */
data class HostAgent(
    val agent: String,
    val status: String,
    val agentSession: String?,
    val tmuxSession: String,
    val window: String,
    val pane: String,
    val cwd: String?,
    val message: String,
    val updated: Instant?,
    val title: String?,
    val model: String?,
    val prompt: String?,
    val lastReply: String?,
    val approval: PendingApproval?,
)

/** A tool call waiting for the user; [answerable] while a motty-host hook waits for the phone. */
data class PendingApproval(val id: String, val tool: String, val detail: String, val answerable: Boolean)

object HostAgents {
    /** A finished agent moves from Done to Idle after this long. */
    val IDLE_AFTER: Duration = Duration.ofHours(1)

    fun parseSessions(text: String): List<HostAgent> {
        val sessions = JSONObject(text).optJSONArray("sessions") ?: return emptyList()
        return buildList {
            for (i in 0 until sessions.length()) {
                val session = sessions.getJSONObject(i)
                val agents = session.optJSONArray("agents") ?: continue
                for (j in 0 until agents.length()) add(parseAgent(session.getString("name"), agents.getJSONObject(j)))
            }
        }
    }

    /** Every tmux session the report lists, with or without agents. */
    fun parseSessionNames(text: String): List<String> {
        val sessions = JSONObject(text).optJSONArray("sessions") ?: return emptyList()
        return (0 until sessions.length()).map { sessions.getJSONObject(it).getString("name") }
    }

    private fun parseAgent(tmuxSession: String, json: JSONObject) = HostAgent(
        agent = json.optString("agent"),
        status = json.optString("status"),
        agentSession = json.optText("agent_session"),
        tmuxSession = tmuxSession,
        window = json.optString("window"),
        pane = json.optString("pane"),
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

    fun isLive(agentId: String) = agentId.startsWith("live:")

    /**
     * The inbox row for [agent] on [host]. Needs you: an approval or a question; Working; Done for
     * an hour after it finished, then Idle; Idle also for a started agent without a task.
     */
    fun toAgent(host: Host, agent: HostAgent, now: Instant): Agent {
        val project = agent.cwd?.trimEnd('/')?.substringAfterLast('/')?.ifEmpty { null } ?: agent.tmuxSession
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
                    // Claude Code's dialog can also be answered on its screen (motty-host approve).
                    answerable = approval?.answerable == true || agent.agent == "claude",
                )
            }
            "waiting_input" -> Ask.Question(agent.message.ifEmpty { "Waiting for your answer" }, emptyList())
            else -> null
        }
        return Agent(
            id = agentId(host.id, agent.pane),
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
            ),
        )
    }

    private fun kindOf(agent: String) = when (agent) {
        "codex" -> AgentKind.CODEX
        "opencode" -> AgentKind.OPENCODE
        else -> AgentKind.CLAUDE
    }
}
