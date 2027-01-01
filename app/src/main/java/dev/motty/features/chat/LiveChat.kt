package dev.motty.features.chat

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.motty.data.AppSettings
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.push.HostHelper
import dev.motty.push.PushRepository
import dev.motty.session.ExecAccess
import dev.motty.session.SessionController
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.ssh.disconnectQuietly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.schmizz.sshj.SSHClient
import java.io.IOException

/** Push wake signals inside the app: an open Chat View on that host fetches at once. */
object ChatWakes {
    private val flow = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val hosts: SharedFlow<String> get() = flow

    fun signal(hostId: String) {
        flow.tryEmit(hostId)
    }
}

/**
 * SSH connections for Chat View. The live terminal's own connection is shared when it runs over
 * SSH on the same host (exec channels next to the shell); otherwise motty opens one per host and
 * keeps it while a chat is open, so polling never pays for a handshake.
 */
object ChatConnections {
    private val own = HashMap<String, SSHClient>()

    /** Blocks; call off the main thread. [access] comes from [SessionController.execAccess]. */
    @Synchronized
    fun client(context: Context, host: Host, access: ExecAccess?): SSHClient {
        access?.client?.takeIf { it.isConnected && it.isAuthenticated }?.let { return it }
        own[host.id]?.let { existing ->
            if (existing.isConnected && existing.isAuthenticated) return existing
            own.remove(host.id)
            existing.disconnectQuietly()
        }
        val dir = context.applicationContext.filesDir
        val auth = when (host.auth) {
            AuthMethod.KEY -> {
                val keyId = host.keyId ?: throw IOException("No key selected for ${host.label}")
                SshAuth.PrivateKey(SshKeyRepository(dir).privateKey(keyId) ?: throw IOException("The key of ${host.label} was deleted"))
            }
            // Passwords are never stored: only the live terminal's login can be reused.
            AuthMethod.PASSWORD -> SshAuth.Password(
                access?.password ?: throw IOException("Connect to ${host.label} first: Chat View reuses the terminal's password login."),
            )
        }
        // Nobody can confirm a new host key here; the terminal has trusted it already.
        val client = SshConnector.connect(host.hostname, host.port, host.username, auth, TofuHostKeyVerifier(KnownHostRepository(dir)) { false })
        own[host.id] = client
        return client
    }

    /** Closes motty's own connection to [hostId] (not the terminal's). */
    @Synchronized
    fun release(hostId: String) {
        own.remove(hostId)?.let { client -> Thread({ client.disconnectQuietly() }, "motty-chat-close").start() }
    }
}

/**
 * A real Chat View: pages the Claude Code transcript from motty-host, polls while visible (faster
 * while the agent works, at once on a push wake), and sends prompts, keys and approvals to its
 * pane. State is Compose state, changed on the main thread.
 */
class LiveChat(context: Context, val target: ChatTarget) {
    private val app = context.applicationContext

    var log by mutableStateOf(ChatLog())
        private set

    /** The newest reply, for the header, the approval bar and the composer. */
    var page by mutableStateOf<ChatPage?>(null)
        private set

    /** Why the last fetch failed, until one succeeds. */
    var error by mutableStateOf<String?>(null)
        private set

    var loadingEarlier by mutableStateOf(false)
        private set

    /** Prompts typed here that the transcript has not shown yet, oldest first. */
    var pending by mutableStateOf<List<PendingMessage>>(emptyList())
        private set

    /** A short message about the last action, shown once. */
    var notice by mutableStateOf<String?>(null)

    val loaded: Boolean get() = page != null
    val canLoadEarlier: Boolean get() = before != null && !loadingEarlier
    val working: Boolean get() = page?.status == STATUS_WORKING

    private var cursor: String? = null
    private var before: String? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // One prompt at a time, in the order they were typed (the lock is fair).
    private val sendOrder = Mutex()
    private var nextPendingId = 0L

    /** Fetches until cancelled: call while the screen is visible. */
    suspend fun run() = coroutineScope {
        launch { ChatWakes.hosts.collect { if (it == target.hostId) wake.trySend(Unit) } }
        while (true) {
            refresh()
            val pause = when {
                error != null -> ERROR_POLL_MS
                working || page?.pending != null -> WORKING_POLL_MS
                else -> IDLE_POLL_MS
            }
            withTimeoutOrNull(pause) { wake.receive() }
        }
    }

    /** Fetches now instead of at the next poll. */
    fun refreshSoon() {
        wake.trySend(Unit)
    }

    private suspend fun refresh() {
        val args = buildList {
            add("chat")
            addAll(targetArgs())
            addAll(thinkingArgs())
            cursor?.let { addAll(listOf("--after", it)) }
        }
        val reply = call(args) ?: return
        val next = ChatPage.parse(reply)
        if (!next.found) {
            page = next
            log = ChatLog()
            cursor = null
            before = null
            return
        }
        if (next.reset || cursor == null) {
            log = ChatLog().append(next.items)
            before = next.before
        } else if (next.items.isNotEmpty()) {
            log = log.append(next.items)
        }
        cursor = next.cursor ?: cursor
        page = next
        pending = PendingMessages.unresolved(pending, log.items)
    }

    suspend fun loadEarlier() {
        val from = before ?: return
        loadingEarlier = true
        try {
            val reply = call(listOf("chat") + targetArgs() + thinkingArgs() + listOf("--before", from)) ?: return
            val earlier = ChatPage.parse(reply)
            if (earlier.reset) {
                // Another session took over meanwhile; the next poll starts over.
                cursor = null
                refreshSoon()
                return
            }
            val older = log.prepend(earlier.items)
            // Older prompts that look like a waiting one must not count as its arrival.
            pending = PendingMessages.rebase(pending, log.items, older.items)
            log = older
            before = earlier.before
        } finally {
            loadingEarlier = false
        }
    }

    /**
     * Shows [text] at the end of the chat right away, greyed, and types it into the agent's pane
     * after the prompts sent before it. It stays until the transcript shows it; a failed send turns
     * into an error with Retry.
     */
    fun submit(text: String) = queue(text)

    /** Sends a failed prompt again, at the end. */
    fun retry(id: Long) {
        val failed = pending.firstOrNull { it.id == id && it.state == PendingState.FAILED } ?: return
        pending = pending.filterNot { it.id == id }
        queue(failed.text)
    }

    fun discard(id: Long) {
        pending = pending.filterNot { it.id == id }
    }

    private fun queue(text: String) {
        val message = PendingMessage(nextPendingId++, text, PendingMessages.seenBefore(pending, log.items, text))
        pending = pending + message
        scope.launch {
            val sent = sendOrder.withLock { send(text) }
            pending = if (sent) {
                pending.map { if (it.id == message.id) it.copy(state = PendingState.SENT) else it }
            } else {
                PendingMessages.fail(pending, message.id)
            }
        }
    }

    /** Types [text] into the agent's pane and presses Enter. */
    suspend fun send(text: String): Boolean {
        val pane = paneArgs() ?: return false
        val sent = call(listOf("send") + pane, text.toByteArray(), action = true) != null
        if (sent) refreshSoon()
        return sent
    }

    /** Sends keys by their tmux names (Escape, BTab, …) to the agent's pane, also in herdr. */
    suspend fun keys(vararg keys: String) {
        val pane = paneArgs() ?: return
        if (call(listOf("keys") + pane + keys, action = true) != null) refreshSoon()
    }

    suspend fun approve(allow: Boolean) {
        val pane = paneArgs() ?: return
        if (call(listOf("approve") + pane + (if (allow) "yes" else "no"), action = true) != null) refreshSoon()
    }

    /** The agent's pane as motty-host takes it: `--pane %3`, in herdr `--herdr work --pane w1:p3`. */
    private fun paneArgs(): List<String>? {
        val current = page ?: return null
        val pane = current.pane.ifEmpty { null } ?: return null
        return if (current.herdrSession.isNotEmpty()) listOf("--herdr", current.herdrSession, "--pane", pane) else listOf("--pane", pane)
    }

    fun close() = ChatConnections.release(target.hostId)

    // The tmux session, not the pane last seen: a Claude Code started again in another pane shows up.
    /** Settings › Chat View › Expand thinking: fetch Claude's thinking blocks too. */
    private fun thinkingArgs(): List<String> = if (AppSettings.expandThinking.value) listOf("--thinking") else emptyList()

    private fun targetArgs(): List<String> = when {
        target.herdrSession != null -> listOf("--herdr", target.herdrSession) + listOfNotNull(target.pane?.let { "--pane" }, target.pane)
        target.pane != null -> listOf("--pane", target.pane)
        else -> listOf("--tmux-session", checkNotNull(target.tmuxSession))
    }

    /**
     * Runs motty-host on the host and returns its stdout, or null after recording why it failed:
     * in [error] for fetches, in [notice] for the user's [action]s.
     */
    private suspend fun call(args: List<String>, stdin: ByteArray? = null, action: Boolean = false): String? {
        val host = HostRepository(app.filesDir).all().firstOrNull { it.id == target.hostId }
        if (host == null) {
            error = "This host was deleted."
            return null
        }
        val access = SessionController.get(app).execAccess(host.id)
        val helperPath = PushRepository.get(app).get(host.id)?.helperPath
        return try {
            val output = withContext(Dispatchers.IO) {
                val client = ChatConnections.client(app, host, access)
                try {
                    HostHelper.run(client, helperPath, args, stdin)
                } catch (e: IOException) {
                    // A dead connection fails the same way; the next call opens a new one.
                    if (!client.isConnected) ChatConnections.release(host.id)
                    throw e
                }
            }
            if (!action) error = null
            output
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = describe(e)
            if (action) notice = message else error = message
            null
        }
    }

    private fun describe(e: Exception): String {
        val message = e.message ?: e.javaClass.simpleName
        return when {
            message.contains("unknown command") -> "This host's motty-host is too old for Chat View. Update it (see host/README.md)."
            // Helpers from before herdr support have no --herdr flag.
            message.contains("flag provided but not defined: -herdr") ->
                "This host's motty-host is too old for Chat View in herdr. Update it with motty-host update."
            else -> message.removePrefix("motty-host ").trim()
        }
    }

    companion object {
        const val STATUS_WORKING = "working"
        const val STATUS_WAITING_INPUT = "waiting_input"
        private const val WORKING_POLL_MS = 2_500L
        private const val IDLE_POLL_MS = 8_000L
        private const val ERROR_POLL_MS = 15_000L

        private val chats = HashMap<ChatTarget, LiveChat>()

        /** One chat per target for the process, so coming back keeps what was loaded. */
        fun get(context: Context, target: ChatTarget): LiveChat = synchronized(chats) {
            chats.getOrPut(target) { LiveChat(context, target) }
        }
    }
}
