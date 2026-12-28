package dev.motty

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKey
import dev.motty.data.SshKeyRepository
import dev.motty.mosh.MoshTransport
import dev.motty.ssh.HostKeyPrompt
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import dev.motty.ssh.SshTransport
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.terminal.TerminalSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Hosts : Screen

    data class EditHost(val host: Host?) : Screen

    data object Keys : Screen

    data object Terminal : Screen
}

class MottyViewModel(app: Application) : AndroidViewModel(app) {
    private val hostRepository = HostRepository(app.filesDir)
    private val keyRepository = SshKeyRepository(app.filesDir)
    private val knownHosts = KnownHostRepository(app.filesDir)

    var screen by mutableStateOf<Screen>(Screen.Hosts)
    var hosts by mutableStateOf(hostRepository.all().sortedBy { it.label.lowercase() })
        private set
    var keys by mutableStateOf(keyRepository.all())
        private set

    var session by mutableStateOf<TerminalSession?>(null)
        private set
    var sessionHost by mutableStateOf<Host?>(null)
        private set
    var connected by mutableStateOf(false)
        private set

    /** Host waiting for its password before connecting. */
    var passwordPrompt by mutableStateOf<Host?>(null)
        private set

    /** Unknown host key waiting for the user's decision. */
    var hostKeyPrompt by mutableStateOf<HostKeyPrompt?>(null)
        private set
    private var hostKeyAnswer: CompletableDeferred<Boolean>? = null

    fun saveHost(host: Host) {
        hostRepository.save(host)
        refreshHosts()
        screen = Screen.Hosts
    }

    fun deleteHost(host: Host) {
        hostRepository.delete(host.id)
        refreshHosts()
        screen = Screen.Hosts
    }

    fun forgetHostKey(host: Host) {
        knownHosts.forget(KnownHostRepository.address(host.hostname, host.port))
        toast("Saved host key for ${host.hostname} forgotten")
    }

    private fun refreshHosts() {
        hosts = hostRepository.all().sortedBy { it.label.lowercase() }
    }

    fun generateKey(name: String) = keyTask("Key created") {
        val pair = SshKeys.generateEd25519(comment(name))
        keyRepository.add(name, pair.publicKey, pair.privateKey)
    }

    fun importKey(name: String, privateKey: String) = keyTask("Key imported") {
        val pair = SshKeys.import(privateKey, comment(name))
        keyRepository.add(name, pair.publicKey, pair.privateKey)
    }

    fun deleteKey(key: SshKey) {
        keyRepository.delete(key.id)
        keys = keyRepository.all()
    }

    private fun comment(name: String) = "${name.trim().replace(' ', '-').ifBlank { "key" }}@motty"

    private fun keyTask(success: String, task: () -> Unit) {
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) { runCatching(task).exceptionOrNull() }
            keys = keyRepository.all()
            toast(error?.let { "Failed: ${it.message ?: it.javaClass.simpleName}" } ?: success)
        }
    }

    /**
     * Opens `motty://connect?host=<Host.id>[&tmux=<session>]`, the deep link that notifications
     * use. The tmux parameter is reserved for the tmux picker (plan phase 2).
     */
    fun openLink(uri: Uri) {
        if (uri.scheme != "motty" || uri.host != "connect") return
        val host = hosts.firstOrNull { it.id == uri.getQueryParameter("host") } ?: return
        connect(host)
    }

    fun connect(host: Host) {
        if (host.auth == AuthMethod.PASSWORD) passwordPrompt = host else start(host, null)
    }

    fun answerPassword(password: String?) {
        val host = passwordPrompt ?: return
        passwordPrompt = null
        if (password != null) start(host, password)
    }

    private fun start(host: Host, password: String?) {
        closeSession()
        val session = TerminalSession()
        this.session = session
        sessionHost = host
        screen = Screen.Terminal
        session.printLocal("Connecting to ${host.username}@${host.hostname}:${host.port} ...\n")

        viewModelScope.launch(Dispatchers.IO) {
            val verifier = TofuHostKeyVerifier(knownHosts, ::askHostKey)
            try {
                val auth = when (host.auth) {
                    AuthMethod.PASSWORD -> SshAuth.Password(password.orEmpty())
                    AuthMethod.KEY -> {
                        val keyId = checkNotNull(host.keyId) { "No key selected for this host" }
                        SshAuth.PrivateKey(checkNotNull(keyRepository.privateKey(keyId)) { "The host's key was deleted" })
                    }
                }
                val client = SshConnector.connect(host.hostname, host.port, host.username, auth, verifier)
                val transport = if (host.useMosh) {
                    session.printLocal("Starting mosh-server ...\n")
                    MoshTransport.start(getApplication(), client, session.cols, session.rows)
                } else {
                    SshTransport.start(client, session.cols, session.rows)
                }
                if (this@MottyViewModel.session !== session) {
                    transport.close()
                    return@launch
                }
                withContext(Dispatchers.Main) { connected = true }
                session.attach(transport) { error ->
                    session.printLocal(if (error != null) "\r\n[connection lost: ${error.message}]\n" else "\r\n[connection closed]\n")
                    viewModelScope.launch { if (this@MottyViewModel.session === session) connected = false }
                }
            } catch (e: Exception) {
                val changed = verifier.changedKey
                session.printLocal(
                    if (changed != null) {
                        "$RED WARNING: the host key for ${changed.address} has changed.$RESET\n" +
                            "Trusted: ${changed.previousFingerprint}\nOffered: ${changed.fingerprint} (${changed.keyType})\n" +
                            "If you expected this, forget the saved host key in the host's settings and connect again.\n"
                    } else {
                        "${RED}Connection failed: ${e.message ?: e.javaClass.simpleName}$RESET\n"
                    },
                )
            }
        }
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

    fun answerHostKey(trust: Boolean) {
        hostKeyPrompt = null
        hostKeyAnswer?.complete(trust)
        hostKeyAnswer = null
    }

    fun disconnect() {
        closeSession()
        screen = Screen.Hosts
    }

    private fun closeSession() {
        answerHostKey(false)
        val old = session ?: return
        session = null
        sessionHost = null
        connected = false
        Thread({ old.close() }, "motty-close").start()
    }

    private fun toast(text: String) = Toast.makeText(getApplication(), text, Toast.LENGTH_SHORT).show()

    override fun onCleared() {
        closeSession()
    }

    private companion object {
        const val RED = "\u001b[31m"
        const val RESET = "\u001b[0m"
    }
}
