package dev.motty.session

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.herdr.HerdrCommands
import dev.motty.mosh.MoshTransport
import dev.motty.ssh.HostKeyPrompt
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshTransport
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.ssh.disconnectQuietly
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.TerminalTransport
import dev.motty.tmux.TmuxCommands
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.userauth.UserAuthException
import java.io.IOException

enum class LinkState { CONNECTING, CONNECTED, RECONNECTING, OFFLINE }

/** What [SessionController.execAccess] hands out: a client to share, a password to reuse. */
class ExecAccess(val client: SSHClient?, val password: String?)

/**
 * Owns the live terminal session for the whole process, so it outlives the activity while
 * [SessionService] keeps the process in the foreground. Runs the multiplexer preflight and the
 * session picker, re-attaches the same tmux or herdr session after a dropped connection, and
 * remembers it in [LiveSessionStore] so [restore] can attach it again after the app was killed.
 *
 * State is Compose state and changes only on the main thread.
 */
class SessionController(context: Context) {
    private val app = context.applicationContext
    private val hostRepository = HostRepository(app.filesDir)
    private val keyRepository = SshKeyRepository(app.filesDir)
    private val knownHosts = KnownHostRepository(app.filesDir)
    private val store = LiveSessionStore(app.filesDir)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var session by mutableStateOf<TerminalSession?>(null)
        private set
    var host by mutableStateOf<Host?>(null)
        private set

    /** The attached tmux or herdr session, or null for a plain shell. */
    var target by mutableStateOf<SessionTarget?>(null)
        private set

    /** The attached tmux session, or null for herdr or a plain shell. */
    val tmuxSession: String? get() = (target as? SessionTarget.Tmux)?.name
    var state by mutableStateOf(LinkState.OFFLINE)
        private set

    /** Host waiting for its password before connecting. */
    var passwordPrompt by mutableStateOf<Host?>(null)
        private set

    /** Unknown host key waiting for the user's decision. */
    var hostKeyPrompt by mutableStateOf<HostKeyPrompt?>(null)
        private set

    /** tmux and herdr sessions waiting for the user's pick. */
    var picker by mutableStateOf<SessionPickerRequest?>(null)
        private set

    private var hostKeyAnswer: CompletableDeferred<Boolean>? = null
    private var pendingTarget: SessionTarget? = null
    private var password: String? = null
    private var tmuxPath: String? = null
    private var herdrPath: String? = null
    private var job: Job? = null

    /** The SSH client under the live transport, if it is SSH. */
    private var liveClient: SSHClient? = null

    /** Set when motty itself drops the connection to reconnect on a new network. */
    private var dropRequested = false

    /** Reconnecting gave up; coming back to the app tries again. */
    private var resumable = false
    private var network: Network? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            scope.launch { onNetwork(network) }
        }
    }

    init {
        connectivity.registerDefaultNetworkCallback(networkCallback)
    }

    /**
     * Connects to [host], attaching [requested] directly or asking which session to use. A target
     * that could not be typed into a shell safely is dropped.
     */
    fun connect(host: Host, requested: SessionTarget? = null) {
        val valid = requested?.takeIf { it.isValid }
        if (valid != null && session != null && this.host?.id == host.id && isAttached(valid)) return
        if (host.auth == AuthMethod.PASSWORD) {
            pendingTarget = valid
            passwordPrompt = host
        } else {
            start(host, null, valid)
        }
    }

    /** The same session is open already; herdr focus targets are not applied to it then. */
    private fun isAttached(requested: SessionTarget): Boolean = when (requested) {
        is SessionTarget.Tmux -> target == requested
        is SessionTarget.Herdr -> target == requested.withoutFocus()
    }

    fun answerPassword(password: String?) {
        val host = passwordPrompt ?: return
        passwordPrompt = null
        val requested = pendingTarget
        pendingTarget = null
        if (password != null) start(host, password, requested) else store.clear()
    }

    /** Attaches the session that was live when the app was killed, if there is one. */
    fun restore() {
        if (session != null || passwordPrompt != null) return
        val record = store.load() ?: return
        val host = hostRepository.all().firstOrNull { it.id == record.hostId }
        if (host == null) {
            store.clear()
            return
        }
        connect(host, record.target)
    }

    /** The app came to the foreground: retry a lost connection now instead of after the backoff. */
    fun retryNow() {
        val terminal = session ?: return
        // Starting the service from the background may have been refused; now it is allowed.
        if (state != LinkState.OFFLINE) SessionService.start(app)
        if (state == LinkState.RECONNECTING) {
            wake.trySend(Unit)
        } else if (state == LinkState.OFFLINE && resumable) {
            reconnect(terminal, "retrying")
        }
    }

    fun answerPicker(choice: SessionTarget?) {
        val request = picker ?: return
        picker = null
        request.answer.complete(choice)
    }

    fun answerHostKey(trust: Boolean) {
        hostKeyPrompt = null
        hostKeyAnswer?.complete(trust)
        hostKeyAnswer = null
    }

    /**
     * For exec channels next to the terminal (Chat View): the live session's SSH client on
     * [hostId] when the terminal runs over SSH there, and the password it logged in with, so a
     * second connection needs no prompt. Null if the live session is on another host. Main thread.
     */
    fun execAccess(hostId: String): ExecAccess? {
        if (host?.id != hostId) return null
        return ExecAccess(liveClient.takeIf { state == LinkState.CONNECTED }, password)
    }

    /**
     * The attached tmux session on [hostId] was renamed from [from] to [to] (from the Spaces
     * menu): re-attach the new name from now on, or `tmux new -A` would start the old one again.
     */
    fun renamed(hostId: String, from: String, to: String) {
        val attached = host ?: return
        if (attached.id != hostId || tmuxSession != from) return
        target = SessionTarget.Tmux(to)
        store.save(LiveSessionRecord(hostId, SessionTarget.Tmux(to)))
    }

    /** Closes the session on the user's request; the tmux or herdr session keeps running on the host. */
    fun disconnect() {
        closeSession()
        store.clear()
        SessionService.stop(app)
    }

    private fun start(host: Host, password: String?, requested: SessionTarget?) {
        closeSession()
        val terminal = TerminalSession()
        session = terminal
        this.host = host
        this.password = password
        state = LinkState.CONNECTING
        terminal.printLocal("Connecting to ${host.username}@${host.hostname}:${host.port} ...\n")

        job = scope.launch {
            val verifier = TofuHostKeyVerifier(knownHosts, ::askHostKey)
            var client: SSHClient? = null
            try {
                // Assigned inside the block, so a client that connects after a cancel is still closed below.
                withContext(Dispatchers.IO) { client = connectClient(host, password, verifier) }
                val connected = checkNotNull(client)
                val chosen = chooseTarget(terminal, host, connected, requested)
                open(terminal, host, connected, chosen)
                client = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                terminal.printLocal(failureText(e, verifier))
                state = LinkState.OFFLINE
            } finally {
                client?.let(::disconnectInBackground)
            }
        }
    }

    /**
     * Runs the preflight and returns the session to attach: [requested] if its multiplexer is
     * installed, else the user's pick when tmux or herdr sessions exist. Null means a plain shell.
     */
    private suspend fun chooseTarget(terminal: TerminalSession, host: Host, client: SSHClient, requested: SessionTarget?): SessionTarget? {
        val info = try {
            withContext(Dispatchers.IO) { MultiplexerPreflight.run(client) }
        } catch (e: IOException) {
            terminal.printLocal("Session check failed (${e.message}), starting a plain shell\n")
            return null
        }
        tmuxPath = info.tmux.tmuxPath
        herdrPath = info.herdr.herdrPath
        if (requested != null) {
            val installed = when (requested) {
                is SessionTarget.Tmux -> tmuxPath != null
                is SessionTarget.Herdr -> herdrPath != null
            }
            if (installed) return requested
            terminal.printLocal("${requested.multiplexer} is not installed on this host, starting a plain shell\n")
            return null
        }
        if (info.tmux.sessions.isEmpty() && info.herdr.sessions.isEmpty()) return null
        val withWorkspaces = try {
            withContext(Dispatchers.IO) { MultiplexerPreflight.withHerdrWorkspaces(client, info) }
        } catch (_: IOException) {
            info
        }
        val request = SessionPickerRequest(
            host.label,
            tmux = withWorkspaces.tmux.sessions.takeIf { tmuxPath != null },
            herdr = withWorkspaces.herdr.sessions.takeIf { herdrPath != null },
        )
        picker = request
        try {
            return request.answer.await()
        } finally {
            if (picker === request) picker = null
        }
    }

    /**
     * Opens the shell over SSH or Mosh on [client], which the transport owns from then on, and
     * attaches it, or closes it if the session is gone meanwhile.
     */
    private suspend fun open(terminal: TerminalSession, host: Host, client: SSHClient, chosen: SessionTarget?) {
        if (host.useMosh) terminal.printLocal("Starting mosh-server ...\n")
        var opened: TerminalTransport? = null
        try {
            withContext(Dispatchers.IO) {
                opened = if (host.useMosh) {
                    MoshTransport.start(app, client, terminal.cols, terminal.rows)
                } else {
                    SshTransport.start(client, terminal.cols, terminal.rows)
                }
            }
        } catch (e: CancellationException) {
            opened?.let(::closeInBackground)
            throw e
        }
        val transport = checkNotNull(opened)
        if (session !== terminal) {
            closeInBackground(transport)
            return
        }
        // Mosh has closed the SSH connection already.
        liveClient = client.takeIf { !host.useMosh }
        attach(terminal, transport, chosen)
    }

    private fun attach(terminal: TerminalSession, transport: TerminalTransport, chosen: SessionTarget?) {
        terminal.attach(transport) { error -> scope.launch { onTransportClosed(terminal, error) } }
        val command = when (chosen) {
            is SessionTarget.Tmux -> tmuxPath?.let { TmuxCommands.attach(it, chosen.name) }
            is SessionTarget.Herdr -> herdrPath?.let { HerdrCommands.attach(it, chosen) }
            null -> null
        }
        if (command != null) terminal.send(command.toByteArray())
        // Focus once: a re-attach must not undo what the user focused in herdr since.
        val attached = chosen.takeIf { command != null }.let { if (it is SessionTarget.Herdr) it.withoutFocus() else it }
        target = attached
        // tmux scrolls its copy mode 5 rows per wheel click; herdr and programs like vim scroll 3.
        terminal.rowsPerWheelStep =
            if (attached is SessionTarget.Tmux) TerminalSession.TMUX_ROWS_PER_WHEEL_STEP else TerminalSession.ROWS_PER_WHEEL_STEP
        state = LinkState.CONNECTED
        resumable = false
        val host = host ?: return
        if (attached != null) store.save(LiveSessionRecord(host.id, attached)) else store.clear()
        SessionService.start(app)
    }

    private fun onTransportClosed(terminal: TerminalSession, error: IOException?) {
        if (session !== terminal) return
        liveClient = null
        val dropped = error != null || dropRequested
        dropRequested = false
        if (dropped && target != null) {
            reconnect(terminal, error?.message ?: "network changed")
            return
        }
        terminal.printLocal(if (error != null) "\n[connection lost: ${error.message}]\n" else "\n[connection closed]\n")
        state = LinkState.OFFLINE
        // The shell or the multiplexer client ended (exit or detach): nothing left to re-attach.
        store.clear()
        SessionService.stop(app)
    }

    /** Reconnects with backoff and re-attaches [target] in the same terminal. */
    private fun reconnect(terminal: TerminalSession, reason: String) {
        val host = host ?: return
        state = LinkState.RECONNECTING
        terminal.printLocal("\n[connection lost: $reason; reconnecting ...]\n")
        job?.cancel()
        job = scope.launch {
            val giveUpAt = SystemClock.elapsedRealtime() + GIVE_UP_MS
            var backoff = FIRST_RETRY_MS
            while (session === terminal) {
                // Nobody can answer a host key dialog in the background; the key is known anyway.
                var unknownKey = false
                val verifier = TofuHostKeyVerifier(knownHosts) {
                    unknownKey = true
                    false
                }
                var client: SSHClient? = null
                try {
                    withContext(Dispatchers.IO) { client = connectClient(host, password, verifier) }
                    open(terminal, host, checkNotNull(client), target)
                    client = null
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is UserAuthException || unknownKey || verifier.changedKey != null) {
                        terminal.printLocal(failureText(e, verifier))
                        state = LinkState.OFFLINE
                        return@launch
                    }
                    if (SystemClock.elapsedRealtime() > giveUpAt) {
                        terminal.printLocal("[could not reconnect: ${e.message ?: e.javaClass.simpleName}]\n")
                        state = LinkState.OFFLINE
                        resumable = true
                        return@launch
                    }
                } finally {
                    client?.let(::disconnectInBackground)
                }
                withTimeoutOrNull(backoff) { wake.receive() }
                backoff = (backoff * 2).coerceAtMost(MAX_RETRY_MS)
            }
        }
    }

    private fun onNetwork(network: Network) {
        val previous = this.network
        this.network = network
        when (state) {
            LinkState.RECONNECTING -> wake.trySend(Unit)
            // A new default network usually means the old socket is dead or soon will be; with a
            // multiplexer it is cheaper to re-attach now than to wait for the keepalive. Mosh roams.
            LinkState.CONNECTED -> if (previous != null && previous != network && target != null && host?.useMosh != true) {
                dropRequested = true
                session?.disconnect()
            }
            else -> {}
        }
    }

    private fun connectClient(host: Host, password: String?, verifier: TofuHostKeyVerifier): SSHClient {
        val auth = when (host.auth) {
            AuthMethod.PASSWORD -> SshAuth.Password(password.orEmpty())
            AuthMethod.KEY -> {
                val keyId = checkNotNull(host.keyId) { "No key selected for this host" }
                SshAuth.PrivateKey(checkNotNull(keyRepository.privateKey(keyId)) { "The host's key was deleted" })
            }
        }
        return SshConnector.connect(host.hostname, host.port, host.username, auth, verifier)
    }

    /** Called on the SSH thread; blocks until the user answers the dialog. */
    private fun askHostKey(prompt: HostKeyPrompt): Boolean = runBlocking {
        val answer = CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) {
            hostKeyAnswer = answer
            hostKeyPrompt = prompt
        }
        answer.await()
    }

    private fun closeSession() {
        job?.cancel()
        job = null
        answerHostKey(false)
        answerPicker(null)
        val old = session ?: return
        session = null
        host = null
        target = null
        tmuxPath = null
        herdrPath = null
        password = null
        liveClient = null
        dropRequested = false
        resumable = false
        state = LinkState.OFFLINE
        Thread({ old.close() }, "motty-close").start()
    }

    private fun disconnectInBackground(client: SSHClient) {
        Thread({ client.disconnectQuietly() }, "motty-close").start()
    }

    private fun closeInBackground(transport: TerminalTransport) {
        Thread({ transport.close() }, "motty-close").start()
    }

    private fun failureText(e: Exception, verifier: TofuHostKeyVerifier): String {
        val changed = verifier.changedKey ?: return "${RED}Connection failed: ${e.message ?: e.javaClass.simpleName}$RESET\n"
        return "$RED WARNING: the host key for ${changed.address} has changed.$RESET\n" +
            "Trusted: ${changed.previousFingerprint}\nOffered: ${changed.fingerprint} (${changed.keyType})\n" +
            "If you expected this, forget the saved host key in the host's settings and connect again.\n"
    }

    /** Breaks the SSH socket the way a lost network does. */
    @VisibleForTesting
    internal fun breakConnectionForTest() {
        val client = liveClient ?: return
        Thread({ client.socket?.close() }, "motty-test-break").start()
    }

    /** Drops everything like a killed process would, keeping the stored live session. */
    @VisibleForTesting
    internal fun shutdownForTest() {
        connectivity.unregisterNetworkCallback(networkCallback)
        closeSession()
    }

    companion object {
        private const val FIRST_RETRY_MS = 1_000L
        private const val MAX_RETRY_MS = 30_000L
        private const val GIVE_UP_MS = 60 * 60_000L
        private const val RED = "\u001b[31m"
        private const val RESET = "\u001b[0m"

        @Volatile
        private var instance: SessionController? = null

        /** The process-wide controller. */
        fun get(context: Context): SessionController =
            instance ?: synchronized(this) { instance ?: SessionController(context).also { instance = it } }
    }
}
