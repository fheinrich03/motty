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
import dev.motty.tmux.TmuxPickerRequest
import dev.motty.tmux.TmuxPreflight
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

/**
 * Owns the live terminal session for the whole process, so it outlives the activity while
 * [SessionService] keeps the process in the foreground. Runs the tmux preflight and picker,
 * re-attaches the same tmux session after a dropped connection, and remembers it in
 * [LiveSessionStore] so [restore] can attach it again after the app was killed.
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

    /** The attached tmux session, or null for a plain shell. */
    var tmuxSession by mutableStateOf<String?>(null)
        private set
    var state by mutableStateOf(LinkState.OFFLINE)
        private set

    /** Host waiting for its password before connecting. */
    var passwordPrompt by mutableStateOf<Host?>(null)
        private set

    /** Unknown host key waiting for the user's decision. */
    var hostKeyPrompt by mutableStateOf<HostKeyPrompt?>(null)
        private set

    /** tmux sessions waiting for the user's pick. */
    var tmuxPicker by mutableStateOf<TmuxPickerRequest?>(null)
        private set

    private var hostKeyAnswer: CompletableDeferred<Boolean>? = null
    private var pendingTmux: String? = null
    private var password: String? = null
    private var tmuxPath: String? = null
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

    /** Connects to [host], attaching tmux session [tmux] directly or asking which one to use. */
    fun connect(host: Host, tmux: String? = null) {
        val target = tmux?.takeIf { TmuxCommands.isValidName(it) }
        if (target != null && session != null && this.host?.id == host.id && tmuxSession == target) return
        if (host.auth == AuthMethod.PASSWORD) {
            pendingTmux = target
            passwordPrompt = host
        } else {
            start(host, null, target)
        }
    }

    fun answerPassword(password: String?) {
        val host = passwordPrompt ?: return
        passwordPrompt = null
        val tmux = pendingTmux
        pendingTmux = null
        if (password != null) start(host, password, tmux) else store.clear()
    }

    /** Attaches the tmux session that was live when the app was killed, if there is one. */
    fun restore() {
        if (session != null || passwordPrompt != null) return
        val record = store.load() ?: return
        val host = hostRepository.all().firstOrNull { it.id == record.hostId }
        if (host == null) {
            store.clear()
            return
        }
        connect(host, record.tmuxSession)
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

    fun answerTmux(name: String?) {
        val request = tmuxPicker ?: return
        tmuxPicker = null
        request.answer.complete(name)
    }

    fun answerHostKey(trust: Boolean) {
        hostKeyPrompt = null
        hostKeyAnswer?.complete(trust)
        hostKeyAnswer = null
    }

    /** Closes the session on the user's request; the tmux session keeps running on the host. */
    fun disconnect() {
        closeSession()
        store.clear()
        SessionService.stop(app)
    }

    private fun start(host: Host, password: String?, tmux: String?) {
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
                val name = chooseTmux(terminal, host, connected, tmux)
                open(terminal, host, connected, name)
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
     * Runs the preflight and returns the tmux session to attach: [requested] if given, else the
     * user's pick when sessions exist. Null means a plain shell.
     */
    private suspend fun chooseTmux(terminal: TerminalSession, host: Host, client: SSHClient, requested: String?): String? {
        val info = try {
            withContext(Dispatchers.IO) { TmuxPreflight.run(client) }
        } catch (e: IOException) {
            terminal.printLocal("tmux check failed (${e.message}), starting a plain shell\n")
            return null
        }
        val path = info.tmuxPath
        if (path == null) {
            if (requested != null) terminal.printLocal("tmux is not installed on this host, starting a plain shell\n")
            return null
        }
        tmuxPath = path
        if (requested != null) return requested
        if (info.sessions.isEmpty()) return null
        val request = TmuxPickerRequest(host.label, info.sessions)
        tmuxPicker = request
        try {
            return request.answer.await()
        } finally {
            if (tmuxPicker === request) tmuxPicker = null
        }
    }

    /**
     * Opens the shell over SSH or Mosh on [client], which the transport owns from then on, and
     * attaches it, or closes it if the session is gone meanwhile.
     */
    private suspend fun open(terminal: TerminalSession, host: Host, client: SSHClient, tmux: String?) {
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
        attach(terminal, transport, tmux)
    }

    private fun attach(terminal: TerminalSession, transport: TerminalTransport, tmux: String?) {
        terminal.attach(transport) { error -> scope.launch { onTransportClosed(terminal, error) } }
        val path = tmuxPath
        val name = tmux.takeIf { path != null }
        if (name != null && path != null) terminal.send(TmuxCommands.attach(path, name).toByteArray())
        tmuxSession = name
        state = LinkState.CONNECTED
        resumable = false
        val host = host ?: return
        if (name != null) store.save(LiveSessionRecord(host.id, name)) else store.clear()
        SessionService.start(app)
    }

    private fun onTransportClosed(terminal: TerminalSession, error: IOException?) {
        if (session !== terminal) return
        liveClient = null
        val dropped = error != null || dropRequested
        dropRequested = false
        if (dropped && tmuxSession != null) {
            reconnect(terminal, error?.message ?: "network changed")
            return
        }
        terminal.printLocal(if (error != null) "\n[connection lost: ${error.message}]\n" else "\n[connection closed]\n")
        state = LinkState.OFFLINE
        // The shell or the tmux client ended (exit or detach): nothing left to re-attach.
        store.clear()
        SessionService.stop(app)
    }

    /** Reconnects with backoff and re-attaches [tmuxSession] in the same terminal. */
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
                    open(terminal, host, checkNotNull(client), tmuxSession)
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
            // A new default network usually means the old socket is dead or soon will be; with tmux
            // it is cheaper to re-attach now than to wait for the keepalive to notice. Mosh roams.
            LinkState.CONNECTED -> if (previous != null && previous != network && tmuxSession != null && host?.useMosh != true) {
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
        answerTmux(null)
        val old = session ?: return
        session = null
        host = null
        tmuxSession = null
        tmuxPath = null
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
