package dev.motty.jump

import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Workspace
import dev.motty.ui.agents.LiveSpace
import dev.motty.ui.agents.SpacesHost
import dev.motty.ui.agents.WorkspaceAgent
import dev.motty.ui.agents.agentKindOf
import dev.motty.ui.agents.agents
import dev.motty.ui.agents.terminalTabs

/** What a row of the jump dialog is; the dialog picks its icon from it. */
enum class JumpType { MACHINE, SESSION, WORKSPACE, TERMINAL, AGENT }

/** Where a tap on a row goes, in terms the same navigation as Spaces and the sidebar understands. */
sealed interface JumpTarget {
    /** The terminal that is open already. */
    data object OpenTerminal : JumpTarget

    data class Machine(val host: String) : JumpTarget

    /** A tmux or herdr session of [space]. */
    data class Session(val space: Workspace) : JumpTarget

    data class HerdrWorkspace(val space: Workspace, val workspaceId: String) : JumpTarget

    data class HerdrTab(val space: Workspace, val tabId: String) : JumpTarget

    /** A pane only herdr sees an agent in. */
    data class HerdrPane(val space: Workspace, val paneId: String) : JumpTarget

    data class HookedAgent(val agent: Agent) : JumpTarget
}

/**
 * One row of the flattened tree: [depth] 0 is a machine, 1 a session, 2 a workspace (or, in tmux,
 * a terminal or agent), 3 a tab or agent in a herdr workspace. [kind] is the plain-text kind
 * shown after the name ("tmux · herdr", "herdr", "workspace", "terminal", "Claude Code"); [alsoMatches]
 * are terms the search finds without showing them.
 */
data class JumpRow(
    val key: String,
    val depth: Int,
    val type: JumpType,
    val name: String,
    val kind: String,
    val target: JumpTarget,
    val meta: String? = null,
    val alsoMatches: List<String> = emptyList(),
    /** herdr's focused workspace. */
    val focused: Boolean = false,
    /** The multiplexer of a session row, for its icon; null for a plain shell. */
    val multiplexer: String? = null,
    val agentKind: AgentKind? = null,
    /** The name herdr or motty-host gives an agent, for its icon. */
    val agentName: String? = null,
    val agentState: AgentState? = null,
    /** The machine's name; every row carries it so a tap can find the saved host. */
    val host: String = "",
)

/**
 * All machines with their sessions, workspaces, tabs and agents as one depth-first list, from the
 * data Spaces and the sidebar show. A session in [workspaces] that [live] shows is listed like any
 * other; a live shell or session Spaces does not know gets a row of its own that returns to it.
 */
fun buildJumpTree(
    hosts: List<SpacesHost>,
    workspaces: List<Workspace>,
    agentsIn: (Workspace) -> List<Agent>,
    live: LiveSpace?,
): List<JumpRow> = buildList {
    for (host in hosts) {
        add(
            JumpRow(
                key = "machine:${host.name}",
                depth = 0,
                type = JumpType.MACHINE,
                name = host.name,
                kind = host.multiplexers.joinToString(" · "),
                target = JumpTarget.Machine(host.name),
                alsoMatches = emptyList(),
                host = host.name,
            ),
        )
        val spaces = workspaces.filter { it.host == host.name }
        val liveHere = live?.takeIf { it.host == host.name }
        if (liveHere != null && spaces.none { liveHere.shows(it) }) {
            add(
                JumpRow(
                    key = "live:${host.name}",
                    depth = 1,
                    type = JumpType.SESSION,
                    name = liveHere.name,
                    kind = liveHere.multiplexer ?: "shell",
                    target = JumpTarget.OpenTerminal,
                    multiplexer = liveHere.multiplexer,
                    host = host.name,
                ),
            )
        }
        for (space in spaces) addSession(space, agentsIn(space))
    }
}

private fun MutableList<JumpRow>.addSession(space: Workspace, spaceAgents: List<Agent>) {
    add(
        JumpRow(
            key = "session:${space.key}",
            depth = 1,
            type = JumpType.SESSION,
            name = space.name,
            kind = space.multiplexer,
            target = JumpTarget.Session(space),
            multiplexer = space.multiplexer,
            host = space.host,
        ),
    )
    if (space.herdr.isEmpty()) {
        for (agent in spaceAgents) add(agentRow(space, agent, tab = null, depth = 2))
        for ((index, shell) in space.shells.withIndex()) {
            add(
                JumpRow(
                    key = "shell:${space.key}:$index",
                    depth = 2,
                    type = JumpType.TERMINAL,
                    name = shell,
                    kind = "terminal",
                    target = JumpTarget.Session(space),
                    host = space.host,
                ),
            )
        }
        return
    }
    for (workspace in space.herdr) {
        add(
            JumpRow(
                key = "workspace:${space.key}:${workspace.id}",
                depth = 2,
                type = JumpType.WORKSPACE,
                name = workspace.label,
                kind = "workspace",
                target = JumpTarget.HerdrWorkspace(space, workspace.id),
                focused = workspace.focused,
                host = space.host,
            ),
        )
        // As in Spaces: the terminal tabs, then the agents, a tab that runs an agent through its agent.
        for (tab in workspace.terminalTabs(spaceAgents)) {
            add(
                JumpRow(
                    key = "tab:${space.key}:${tab.id}",
                    depth = 3,
                    type = JumpType.TERMINAL,
                    name = tab.label,
                    kind = "terminal",
                    target = JumpTarget.HerdrTab(space, tab.id),
                    host = space.host,
                ),
            )
        }
        for (entry in workspace.agents(spaceAgents, spaceAgents)) {
            when (entry) {
                is WorkspaceAgent.Hooked -> add(agentRow(space, entry.agent, entry.tab, depth = 3))
                is WorkspaceAgent.Seen -> add(seenRow(space, entry))
            }
        }
    }
}

private fun agentRow(space: Workspace, agent: Agent, tab: String?, depth: Int): JumpRow {
    val status = if (agent.state == AgentState.NEEDS_YOU) "wants you" else agent.state.label.lowercase()
    return JumpRow(
        key = "agent:${space.key}:${agent.id}",
        depth = depth,
        type = JumpType.AGENT,
        name = agent.title,
        kind = agent.kind.label,
        target = JumpTarget.HookedAgent(agent),
        meta = listOfNotNull(status, tab?.let { "tab $it" }).joinToString(" · "),
        alsoMatches = listOfNotNull("agent", agent.project, agent.model.ifEmpty { null }, tab),
        agentKind = agent.kind,
        agentState = agent.state,
        host = space.host,
    )
}

private fun seenRow(space: Workspace, seen: WorkspaceAgent.Seen): JumpRow {
    val kind = agentKindOf(seen.name)
    return JumpRow(
        key = "pane:${space.key}:${seen.pane.id}",
        depth = 3,
        type = JumpType.AGENT,
        name = seen.pane.label.ifEmpty { kind?.label ?: seen.name },
        // Without a pane title the name is the agent's already.
        kind = if (seen.pane.label.isEmpty()) "agent" else kind?.label ?: seen.name,
        target = JumpTarget.HerdrPane(space, seen.pane.id),
        meta = listOfNotNull("seen by herdr", seen.tab?.let { "tab $it" }).joinToString(" · "),
        alsoMatches = listOfNotNull("agent", seen.name, seen.tab),
        agentKind = kind,
        agentName = seen.name,
        host = space.host,
    )
}

/**
 * The rows [query] leaves. Every blank-separated word must match (case-insensitively, anywhere in
 * it) the row's name, its kind or one of its hidden terms, or the name of a row above it; so
 * `claude` finds the Claude Code agents, `terminal` the plain tabs, `herdr` the herdr sessions,
 * and a machine's or session's name everything below it. A row that matches keeps the rows above
 * it, so the tree stays readable.
 */
fun List<JumpRow>.matching(query: String): List<JumpRow> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return this
    val keep = BooleanArray(size)
    val path = ArrayList<Int>()
    for ((index, row) in withIndex()) {
        while (path.isNotEmpty() && this[path.last()].depth >= row.depth) path.removeAt(path.lastIndex)
        val aboveNames = path.map { this[it].name }
        if (words.all { word -> row.matches(word, aboveNames) }) {
            keep[index] = true
            for (above in path) keep[above] = true
        }
        path.add(index)
    }
    return filterIndexed { index, _ -> keep[index] }
}

private fun JumpRow.matches(word: String, aboveNames: List<String>): Boolean =
    sequenceOf(name, kind).plus(alsoMatches).plus(aboveNames).any { it.contains(word, ignoreCase = true) }
