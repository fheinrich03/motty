package dev.motty.features.agents

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class AgentKind(val label: String, val letters: String) {
    CLAUDE("Claude Code", "CC"),
    CODEX("Codex", "CX"),
    OPENCODE("OpenCode", "OC"),
}

enum class AgentState(val label: String) {
    NEEDS_YOU("Needs you"),
    WORKING("Working"),
    DONE("Done"),
    IDLE("Idle"),
}

/** What an agent that needs you is waiting for. */
sealed interface Ask {
    /**
     * A tool call to allow or deny, e.g. a shell command. Without [answerable] it can only be
     * answered in the terminal.
     */
    data class Approval(val action: String, val command: String, val answerable: Boolean = true) : Ask

    /** A question with suggested answers; any text is also accepted. */
    data class Question(val question: String, val options: List<String>) : Ask
}

data class Agent(
    val id: String,
    val kind: AgentKind,
    val title: String,
    val detail: String,
    val host: String,
    val project: String,
    val branch: String,
    val model: String,
    /** Context window in use, in percent. */
    val context: Int,
    val state: AgentState,
    val ask: Ask? = null,
    val minutesAgo: Int,
    val lastReply: String,
    val archived: Boolean = false,
    val muted: Boolean = false,
    val chief: Boolean = false,
    /** Where a real agent runs; null for the samples. */
    val live: LiveRef? = null,
)

/**
 * A real agent's place: the saved host, its tmux pane and the agent's own session id. An agent in
 * herdr has [herdr] instead: then [tmuxSession] is empty, [window] is herdr's tab id and [pane]
 * herdr's pane id, which no tmux command takes.
 */
data class LiveRef(
    val hostId: String,
    val tmuxSession: String,
    val window: String,
    val pane: String,
    val sessionId: String?,
    val cwd: String?,
    /** The pending approval's request id while a motty-host hook waits for the phone. */
    val requestId: String? = null,
    val herdr: HerdrPlace? = null,
)

/** Where an agent runs in herdr: the session and herdr's public ids, unique within the session. */
data class HerdrPlace(val session: String, val workspace: String, val tab: String, val pane: String)

/** A herdr workspace with its tabs, as motty-host reports it; [focused] is the one herdr shows. */
data class HerdrSpace(val id: String, val label: String, val focused: Boolean, val tabs: List<HerdrTab>) {
    /** A worker's workspace: firstmate marks one it starts for a task by a leading "└" in the label. */
    val isWorker: Boolean get() = label.trimStart().startsWith(WORKER_MARK)

    /** The label without the worker mark; the app draws its own mark. [label] stays the name herdr knows. */
    val displayName: String get() = label.trimStart().removePrefix(WORKER_MARK).trimStart()

    companion object {
        const val WORKER_MARK = "└"
    }
}

/** A tab of a herdr workspace; [active] is the one its workspace shows. */
data class HerdrTab(val id: String, val label: String, val active: Boolean, val panes: List<HerdrPane>)

/** A herdr pane; [agent] is the agent herdr itself sees in it, if any. */
data class HerdrPane(val id: String, val label: String, val focused: Boolean, val agent: String?)

/**
 * A tmux or herdr workspace on a host: a project folder with its agents and plain shells. A real
 * herdr session carries its workspaces in [herdr].
 */
data class Workspace(
    val host: String,
    val name: String,
    val branch: String,
    val unpushed: Int,
    val multiplexer: String,
    val shells: List<String>,
    val dirty: Boolean = false,
    val herdr: List<HerdrSpace> = emptyList(),
) {
    /** tmux and herdr session names may be the same. */
    val key: String get() = if (multiplexer == "tmux") "$host/$name" else "$host/$multiplexer:$name"
}

/**
 * The agents running on the user's hosts, as motty-host will report them. Today only
 * [FakeAgentSource] implements it; the real one will read events from motty-host over SSH.
 */
interface AgentSource {
    val agents: List<Agent>
    val workspaces: List<Workspace>

    fun agent(id: String): Agent? = agents.firstOrNull { it.id == id }

    fun agentsIn(workspace: Workspace): List<Agent> =
        agents.filter { it.host == workspace.host && it.project == workspace.name && !it.archived }

    fun approve(id: String)

    fun deny(id: String)

    fun answer(id: String, text: String)

    fun reply(id: String, text: String)

    fun setArchived(id: String, archived: Boolean)

    fun setMuted(id: String, muted: Boolean)

    fun setChief(id: String, chief: Boolean)

    fun rename(id: String, title: String)

    fun close(id: String)
}

/** Whether [agent] runs in a worker's workspace (a subagent); agents in tmux and the samples are main agents. */
fun AgentSource.isSubagent(agent: Agent): Boolean = agent.runsInWorkerWorkspace(workspaces)

internal fun Agent.runsInWorkerWorkspace(workspaces: List<Workspace>): Boolean {
    val place = live?.herdr ?: return false
    return workspaces.any { space ->
        space.host == host && space.multiplexer == "herdr" && space.name == place.session &&
            space.herdr.any { it.id == place.workspace && it.isWorker }
    }
}

val AgentSource.needsYouCount: Int get() = agents.count { it.state == AgentState.NEEDS_YOU && !it.archived }
val AgentSource.chief: Agent? get() = agents.firstOrNull { it.chief }

/** In-memory sample agents; actions change the list so the flows can be tried out. */
class FakeAgentSource : AgentSource {
    private var list by mutableStateOf(SAMPLE_AGENTS)
    override val agents: List<Agent> get() = list

    override val workspaces: List<Workspace> = SAMPLE_WORKSPACES

    private fun update(id: String, change: (Agent) -> Agent) {
        list = list.map { if (it.id == id) change(it) else it }
    }

    override fun approve(id: String) = update(id) {
        it.copy(state = AgentState.WORKING, ask = null, detail = "Running ${(it.ask as? Ask.Approval)?.command ?: "the step"}", minutesAgo = 0)
    }

    override fun deny(id: String) = update(id) {
        it.copy(state = AgentState.WORKING, ask = null, detail = "Denied, looking for another way", minutesAgo = 0)
    }

    override fun answer(id: String, text: String) = update(id) {
        it.copy(state = AgentState.WORKING, ask = null, detail = "Answered: $text", minutesAgo = 0)
    }

    override fun reply(id: String, text: String) = update(id) {
        it.copy(state = AgentState.WORKING, ask = null, detail = "You: $text", minutesAgo = 0)
    }

    override fun setArchived(id: String, archived: Boolean) = update(id) { it.copy(archived = archived) }

    override fun setMuted(id: String, muted: Boolean) = update(id) { it.copy(muted = muted) }

    override fun setChief(id: String, chief: Boolean) {
        list = list.map { if (it.id == id) it.copy(chief = chief) else if (chief) it.copy(chief = false) else it }
    }

    override fun rename(id: String, title: String) = update(id) { it.copy(title = title) }

    override fun close(id: String) {
        list = list.filterNot { it.id == id }
    }
}

private val SAMPLE_WORKSPACES = listOf(
    Workspace("devbox", "motty", "main", unpushed = 2, multiplexer = "tmux", shells = listOf("gradle"), dirty = true),
    Workspace("devbox", "notes-sync", "feat/conflicts", unpushed = 0, multiplexer = "tmux", shells = emptyList()),
    Workspace("devbox", "dotfiles", "main", unpushed = 0, multiplexer = "tmux", shells = listOf("zsh")),
    Workspace("mini", "kanzlei", "fix/invoice-pdf", unpushed = 1, multiplexer = "herdr", shells = listOf("dev server", "logs"), dirty = true),
    Workspace("mini", "homelab", "main", unpushed = 0, multiplexer = "herdr", shells = listOf("ssh nas")),
)

private val SAMPLE_AGENTS = listOf(
    Agent(
        id = "a1", kind = AgentKind.CLAUDE, title = "Ship the settings redesign",
        detail = "Wants to run git push origin main", host = "devbox", project = "motty", branch = "main",
        model = "opus", context = 64, state = AgentState.NEEDS_YOU,
        ask = Ask.Approval("Run it", "git push origin main"), minutesAgo = 1,
        lastReply = "All screens compile and the tests pass. Ready to push the branch to main.",
    ),
    Agent(
        id = "a2", kind = AgentKind.CODEX, title = "Which PDF library?",
        detail = "pdfkit keeps fonts small; puppeteer renders the HTML as is", host = "mini", project = "kanzlei",
        branch = "fix/invoice-pdf", model = "gpt-5", context = 41, state = AgentState.NEEDS_YOU,
        ask = Ask.Question("Which PDF library should the invoices use?", listOf("pdfkit", "puppeteer", "Keep the current one")),
        minutesAgo = 4,
        lastReply = "Both work. pdfkit is lighter, puppeteer matches the web preview exactly. Which one do you want?",
    ),
    Agent(
        id = "a3", kind = AgentKind.CLAUDE, title = "Fix the flaky reconnect test",
        detail = "Editing SessionControllerTest.kt", host = "devbox", project = "motty", branch = "main",
        model = "sonnet", context = 37, state = AgentState.WORKING, minutesAgo = 6,
        lastReply = "The test waits a fixed 2 s for the network callback. I'm replacing it with a latch.",
    ),
    Agent(
        id = "a4", kind = AgentKind.OPENCODE, title = "Merge conflicting notes",
        detail = "go test ./... · 48 of 61 passed", host = "devbox", project = "notes-sync", branch = "feat/conflicts",
        model = "kimi-k2", context = 72, state = AgentState.WORKING, minutesAgo = 9,
        lastReply = "Three-way merge works for plain text. Front matter still conflicts; looking at it now.",
    ),
    Agent(
        id = "a5", kind = AgentKind.CODEX, title = "Invoice totals were rounded twice",
        detail = "Fixed rounding, 12 tests pass", host = "mini", project = "kanzlei", branch = "fix/invoice-pdf",
        model = "gpt-5", context = 58, state = AgentState.DONE, minutesAgo = 18,
        lastReply = "Totals are now rounded once, after tax. I added a test for the 0.005 case.",
    ),
    Agent(
        id = "a6", kind = AgentKind.CLAUDE, title = "Back up the NAS config",
        detail = "Wrote backup.sh and a systemd timer", host = "mini", project = "homelab", branch = "main",
        model = "haiku", context = 22, state = AgentState.DONE, minutesAgo = 52,
        lastReply = "The timer runs nightly at 03:00 and keeps seven copies.",
    ),
    Agent(
        id = "a7", kind = AgentKind.CLAUDE, title = "Tidy the zsh prompt",
        detail = "Waiting for a new task", host = "devbox", project = "dotfiles", branch = "main",
        model = "sonnet", context = 12, state = AgentState.IDLE, minutesAgo = 190,
        lastReply = "Prompt now shows the git branch only inside repositories.",
    ),
    Agent(
        id = "a8", kind = AgentKind.CODEX, title = "Draft the 0.2 release notes",
        detail = "Notes for 0.2 in CHANGELOG.md", host = "devbox", project = "motty", branch = "main",
        model = "gpt-5", context = 30, state = AgentState.DONE, minutesAgo = 400, archived = true,
        lastReply = "Draft is in CHANGELOG.md under 0.2.0.",
    ),
)

/** "now", "4m", "3h", "2d". */
fun ago(minutes: Int): String = when {
    minutes < 1 -> "now"
    minutes < 60 -> "${minutes}m"
    minutes < 60 * 24 -> "${minutes / 60}h"
    else -> "${minutes / (60 * 24)}d"
}
