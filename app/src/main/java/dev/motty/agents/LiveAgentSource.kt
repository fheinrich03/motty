package dev.motty.agents

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentSource
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.agents.LiveRef
import dev.motty.features.agents.Workspace
import dev.motty.push.HelperMissingException
import dev.motty.push.PushRepository
import dev.motty.session.SessionTarget
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.ui.design.NOT_ACTIVE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.schmizz.sshj.SSHClient
import java.time.Instant

/** What the inbox knows about one saved host: its tmux and herdr sessions and agents, or why it has none to show. */
data class HostInbox(
    val hostId: String,
    val label: String,
    val agents: List<Agent>,
    val problem: String? = null,
    val sessions: List<HostSession> = emptyList(),
)

/**
 * The agents on the saved hosts, read from motty-host over SSH (`sessions --json`). It fetches
 * when asked: on app start and foreground, after a push wake, on pull-to-refresh and after an
 * action; it never polls. Like the push fetch it uses only key logins with a trusted host key,
 * one connection per host and fetch, and at most one fetch per host at a time.
 *
 * Approvals go to the motty-host hook that holds Claude Code's permission request
 * (`motty-host answer`); without one, Claude Code's prompt is answered on its screen
 * (`motty-host approve`). Replies are typed into the agent's pane (`motty-host send`).
 * Archive, mute, Chief, rename and close stay previews.
 */
class LiveAgentSource(
    context: Context,
    private val hosts: HostRepository,
    private val keys: SshKeyRepository,
    private val knownHosts: KnownHostRepository,
    private val push: PushRepository,
) : AgentSource {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val fetches = mutableMapOf<String, Job>()

    var inboxes by mutableStateOf<List<HostInbox>>(emptyList())
        private set

    /** A pull-to-refresh is running. */
    var refreshing by mutableStateOf(false)
        private set

    /** Shows a short message; a toast unless a test replaces it. */
    var notify: (String) -> Unit = { Toast.makeText(app, it, Toast.LENGTH_SHORT).show() }

    override val agents: List<Agent> get() = inboxes.flatMap { it.agents }

    /** Every tmux and herdr session on the saved hosts, as Spaces and the terminal sidebar show them. */
    override val workspaces: List<Workspace>
        get() = inboxes.flatMap { inbox ->
            inbox.sessions.map { session ->
                Workspace(
                    host = inbox.label,
                    name = session.name,
                    branch = "",
                    unpushed = 0,
                    multiplexer = session.multiplexer,
                    shells = emptyList(),
                    herdr = session.workspaces,
                )
            }
        }

    override fun agentsIn(workspace: Workspace): List<Agent> = agents.filter { agent ->
        val live = agent.live
        val inSession = if (workspace.multiplexer == "herdr") live?.herdr?.session == workspace.name else live?.herdr == null && live?.tmuxSession == workspace.name
        agent.host == workspace.host && inSession && !agent.archived
    }

    /** Hosts that could not be asked, with the reason. */
    val problems: List<HostInbox> get() = inboxes.filter { it.problem != null }

    /** Fetches the agents of [hostIds] (all saved hosts if null) in the background; any thread. */
    fun refresh(hostIds: Collection<String>? = null) {
        scope.launch { startFetches(hostIds) }
    }

    /** Pull-to-refresh: asks every host and shows the indicator until all answered; main thread. */
    fun pullToRefresh() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            val started = System.currentTimeMillis()
            startFetches(null)
            fetches.values.toList().joinAll()
            // Long enough for the indicator to settle when nothing had to be fetched.
            delay((MIN_PULL_MS - (System.currentTimeMillis() - started)).coerceAtLeast(0))
            refreshing = false
        }
    }

    private fun startFetches(hostIds: Collection<String>?) {
        for (host in hostsFor(hostIds)) {
            if (fetches[host.id]?.isActive == true) continue
            fetches[host.id] = scope.launch {
                apply(fetch(host))
                fetches.remove(host.id)
            }
        }
        dropRemovedHosts()
    }

    /** Fetches now and returns when every host answered; for tests. */
    suspend fun refreshNow(hostIds: Collection<String>? = null) = coroutineScope {
        hostsFor(hostIds).map { host -> async { fetch(host) } }.awaitAll().forEach { withContext(Dispatchers.Main) { apply(it) } }
        withContext(Dispatchers.Main) { dropRemovedHosts() }
    }

    private fun hostsFor(hostIds: Collection<String>?): List<Host> =
        hosts.all().filter { hostIds == null || it.id in hostIds }.sortedBy { it.label.lowercase() }

    private fun apply(inbox: HostInbox) {
        val previous = inboxes.firstOrNull { it.hostId == inbox.hostId }
        // A failed fetch keeps the agents seen last, with the reason next to them.
        val merged = if (inbox.problem != null && previous != null) inbox.copy(agents = previous.agents, sessions = previous.sessions) else inbox
        inboxes = (inboxes.filterNot { it.hostId == inbox.hostId } + merged).sortedBy { it.label.lowercase() }
    }

    private fun dropRemovedHosts() {
        val saved = hosts.all().map { it.id }.toSet()
        if (inboxes.any { it.hostId !in saved }) inboxes = inboxes.filter { it.hostId in saved }
    }

    /** Why the inbox cannot ask [host] in the background, or null if it can. */
    private fun problemWith(host: Host): String? = when {
        host.auth != AuthMethod.KEY -> "Uses a password. Switch it to a key login to see its agents here."
        host.keyId == null || keys.all().none { it.id == host.keyId } -> "Its SSH key was deleted."
        knownHosts.find(KnownHostRepository.address(host.hostname, host.port)) == null -> "Connect once to trust its host key."
        else -> null
    }

    private suspend fun fetch(host: Host): HostInbox {
        problemWith(host)?.let { return HostInbox(host.id, host.label, emptyList(), it) }
        return withContext(Dispatchers.IO) {
            try {
                val (sessions, found) = withHost(host) { client, helper -> AgentCommands.sessionsAndAgents(client, helper) }
                val now = Instant.now()
                HostInbox(host.id, host.label, found.map { HostAgents.toAgent(host, it, now) }, sessions = sessions)
            } catch (e: HelperMissingException) {
                HostInbox(host.id, host.label, emptyList(), "motty-host is not installed.")
            } catch (e: Exception) {
                HostInbox(host.id, host.label, emptyList(), "Could not ask: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun <T> withHost(host: Host, block: (SSHClient, String?) -> T): T {
        val client = SshConnector.connect(
            host.hostname,
            host.port,
            host.username,
            SshAuth.PrivateKey(checkNotNull(keys.privateKey(checkNotNull(host.keyId)))),
            TofuHostKeyVerifier(knownHosts) { false },
        )
        return client.use { block(it, push.get(host.id)?.helperPath) }
    }

    private fun withHost(ref: LiveRef, block: (SSHClient, String?) -> Unit) {
        val host = hosts.all().firstOrNull { it.id == ref.hostId } ?: error("The host was deleted.")
        withHost(host, block)
    }

    // --- actions ---

    override fun approve(id: String) = decide(id, allow = true)

    override fun deny(id: String) = decide(id, allow = false)

    private fun decide(id: String, allow: Boolean) {
        val agent = agent(id) ?: return
        val ref = agent.live ?: return
        if ((agent.ask as? Ask.Approval)?.answerable != true) {
            notify("Answer this one in the terminal.")
            return
        }
        act(agent, if (allow) "Allowed" else "Denied") { decideNow(ref, allow) }
    }

    /** Sends allow or deny for [ref]'s pending approval; throws with the reason on failure. */
    suspend fun decideNow(ref: LiveRef, allow: Boolean) = withContext(Dispatchers.IO) {
        withHost(ref) { client, helper ->
            val requestId = ref.requestId
            if (requestId != null) {
                AgentCommands.answer(client, helper, requestId, allow)
            } else {
                AgentCommands.approveOnScreen(client, helper, ref, allow)
            }
        }
    }

    override fun answer(id: String, text: String) = reply(id, text)

    override fun reply(id: String, text: String) {
        val agent = agent(id) ?: return
        val ref = agent.live ?: return
        if (text.isBlank()) return
        if (agent.ask is Ask.Approval) {
            notify("Allow or deny first; the reply would answer the prompt.")
            return
        }
        act(agent, "You: ${text.trim()}") { sendNow(ref, text) }
    }

    /** Types [text] into the agent's pane and presses Enter. */
    suspend fun sendNow(ref: LiveRef, text: String) = withContext(Dispatchers.IO) {
        withHost(ref) { client, helper -> AgentCommands.send(client, helper, ref, text) }
    }

    /** Selects the agent's pane on its host, then runs [open] (also if that failed or took long). */
    fun focusThenOpen(agent: Agent, open: () -> Unit) {
        val ref = agent.live ?: return open()
        val herdr = ref.herdr
        if (herdr != null) return focusHerdrThenOpen(ref.hostId, SessionTarget.Herdr(herdr.session, herdr.workspace, herdr.tab, herdr.pane), open)
        focusThen(open, agent.title) { withHost(ref) { client, helper -> AgentCommands.focus(client, helper, ref.pane) } }
    }

    /**
     * Selects [target]'s workspace, tab or pane in its herdr session on [hostId], then runs
     * [open], also if that failed or took long. herdr moves every client of the session, so this
     * also switches a terminal that shows the session already. Asks the host again after.
     */
    fun focusHerdrThenOpen(hostId: String, target: SessionTarget.Herdr, open: () -> Unit) {
        val host = hosts.all().firstOrNull { it.id == hostId } ?: return open()
        val what = listOfNotNull(target.workspace, target.tab, target.pane).firstOrNull() ?: target.name
        focusThen(open, what) {
            withHost(host) { client, helper -> AgentCommands.focusHerdr(client, helper, target) }
            refresh(listOf(hostId))
        }
    }

    /**
     * Runs [focus] on the host, then [open] once it is done or took too long. A failed focus is
     * said out loud: the terminal then still shows what was focused before, not [what].
     */
    private fun focusThen(open: () -> Unit, what: String, focus: () -> Unit) {
        scope.launch {
            // Not withContext: it would wait out a hanging SSH connect despite the timeout.
            val focusing = scope.async(Dispatchers.IO) { runCatching(focus) }
            withTimeoutOrNull(FOCUS_TIMEOUT_MS) { focusing.await() }
            open()
            focusing.await().exceptionOrNull()?.let { notify("Could not switch to $what: ${it.message ?: it.javaClass.simpleName}") }
        }
    }

    /**
     * Runs a Spaces menu [command] on [hostId] and asks the host again right after, so the tree
     * shows the change. [then] gets, on the main thread, where to open what the command created
     * (null for the others); failures show as a message.
     */
    fun manage(hostId: String, command: SpaceCommand, then: (SessionTarget?) -> Unit = {}) {
        val host = hosts.all().firstOrNull { it.id == hostId } ?: return notify("The host was deleted.")
        problemWith(host)?.let { return notify(it) }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { withHost(host) { client, helper -> SpaceCommands.run(client, helper, command) } }
            }
            result.onSuccess(then).onFailure { notify(it.message ?: it.javaClass.simpleName) }
            // A fetch that started before the command would show the old tree.
            fetches[hostId]?.join()
            refresh(listOf(hostId))
        }
    }

    /** Runs [action] for [agent], shows it as working right away and asks the host again after. */
    private fun act(agent: Agent, detail: String, action: suspend () -> Unit) {
        val ref = agent.live ?: return
        scope.launch {
            val error = runCatching { action() }.exceptionOrNull()
            if (error == null) {
                update(agent.id) { it.copy(state = AgentState.WORKING, ask = null, detail = detail, minutesAgo = 0) }
            } else {
                notify(error.message ?: error.javaClass.simpleName)
            }
            delay(REFRESH_AFTER_ACTION_MS)
            refresh(listOf(ref.hostId))
        }
    }

    private fun update(id: String, change: (Agent) -> Agent) {
        inboxes = inboxes.map { inbox -> inbox.copy(agents = inbox.agents.map { if (it.id == id) change(it) else it }) }
    }

    override fun setArchived(id: String, archived: Boolean) = notify("$NOT_ACTIVE: archiving agents")

    override fun setMuted(id: String, muted: Boolean) = notify("$NOT_ACTIVE: muting an agent")

    override fun setChief(id: String, chief: Boolean) = notify("$NOT_ACTIVE: Chief")

    override fun rename(id: String, title: String) = notify("$NOT_ACTIVE: renaming an agent")

    /** Closes the agent's tmux or herdr pane, which ends the agent. */
    override fun close(id: String) {
        val live = agents.firstOrNull { it.id == id }?.live ?: return
        val herdr = live.herdr
        val pane = if (herdr != null) SpaceItem.HerdrPane(herdr.session, herdr.pane) else SpaceItem.TmuxPane(live.tmuxSession, live.pane)
        manage(live.hostId, SpaceCommand.Close(pane))
    }

    companion object {
        private const val FOCUS_TIMEOUT_MS = 4_000L
        private const val MIN_PULL_MS = 400L
        private const val REFRESH_AFTER_ACTION_MS = 1_500L

        @Volatile
        private var instance: LiveAgentSource? = null

        /** The app-wide inbox. */
        fun get(context: Context): LiveAgentSource = instance ?: synchronized(this) {
            instance ?: create(context).also { instance = it }
        }

        /** The inbox if the process made one already; a push wake refreshes it then. */
        fun peek(): LiveAgentSource? = instance

        fun create(context: Context, dir: java.io.File = context.applicationContext.filesDir): LiveAgentSource = LiveAgentSource(
            context,
            HostRepository(dir),
            SshKeyRepository(dir),
            KnownHostRepository(dir),
            if (dir == context.applicationContext.filesDir) PushRepository.get(context) else PushRepository(dir),
        )
    }
}
