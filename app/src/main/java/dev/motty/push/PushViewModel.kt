package dev.motty.push

import android.app.Activity
import android.app.Application
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.ssh.HostKeyPrompt
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.TofuHostKeyVerifier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import org.unifiedpush.android.connector.UnifiedPush

/**
 * The push screen: enables push per host. Enabling registers a UnifiedPush instance for the host
 * (the distributor answers with an endpoint) and then pairs that endpoint with motty-host over SSH.
 */
class PushViewModel(app: Application) : AndroidViewModel(app) {
    private val hostRepository = HostRepository(app.filesDir)
    private val keyRepository = SshKeyRepository(app.filesDir)
    private val knownHosts = KnownHostRepository(app.filesDir)
    val push = PushRepository.get(app)

    val hosts: List<Host> = hostRepository.all().sortedBy { it.label.lowercase() }

    var distributors by mutableStateOf(UnifiedPush.getDistributors(app))
        private set

    /** What runs for a host right now ("Pairing ..."), shown instead of its state. */
    val busy = mutableStateMapOf<String, String>()

    /** Hosts the user enabled whose endpoint has not been paired yet. */
    private val pending = mutableSetOf<String>()

    var passwordPrompt by mutableStateOf<Host?>(null)
        private set
    private var passwordAnswer: CompletableDeferred<String?>? = null

    var hostKeyPrompt by mutableStateOf<HostKeyPrompt?>(null)
        private set
    private var hostKeyAnswer: CompletableDeferred<Boolean>? = null

    init {
        viewModelScope.launch {
            push.registrations.collect { registrations ->
                for (hostId in pending.toList()) {
                    val registration = registrations[hostId] ?: continue
                    val endpoint = registration.endpoint
                    if (endpoint == null) {
                        // Registration failed: free the row so the user can retry.
                        if (registration.error != null) {
                            pending -= hostId
                            busy.remove(hostId)
                        }
                        continue
                    }
                    pending -= hostId
                    if (!registration.isPaired) hosts.firstOrNull { it.id == hostId }?.let { pair(it, endpoint) }
                }
            }
        }
    }

    fun refreshDistributors() {
        distributors = UnifiedPush.getDistributors(getApplication())
    }

    fun enable(activity: Activity, host: Host) {
        UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { success ->
            if (!success) {
                toast("Pick a push service (the ntfy app) to enable push")
                return@tryUseCurrentOrDefaultDistributor
            }
            UnifiedPush.register(getApplication(), host.id, "motty: ${host.label}")
            val known = push.get(host.id)
            val endpoint = known?.endpoint
            if (known != null && endpoint != null && !known.isPaired) {
                // Pair again: the distributor re-sends the same endpoint, which changes nothing
                // the collector would see, so pair the one we have.
                pair(host, endpoint)
                return@tryUseCurrentOrDefaultDistributor
            }
            // The distributor answers with onNewEndpoint, which the collector above pairs.
            busy[host.id] = "Waiting for the push service ..."
            push.update(host.id) { it.copy(error = null) }
            pending += host.id
        }
    }

    private fun pair(host: Host, endpoint: String) = hostTask(host, "Pairing with motty-host ...") { client ->
        val result = HostHelper.pair(client, endpoint, PushWake.deviceName())
        push.update(host.id) {
            it.copy(pairedEndpoint = endpoint, helperPath = result.helperPath, lastEventId = result.lastEventId ?: it.lastEventId, error = null)
        }
        "Push enabled for ${host.label}"
    }

    fun test(host: Host) = hostTask(host, "Sending a test ...") { client ->
        HostHelper.test(client, push.get(host.id)?.helperPath)
        "Test sent; the notification should arrive in a few seconds"
    }

    fun disable(host: Host) {
        val registration = push.get(host.id)
        pending -= host.id
        UnifiedPush.unregister(getApplication(), host.id)
        val endpoint = registration?.pairedEndpoint
        if (registration == null || endpoint == null) {
            push.remove(host.id)
            return
        }
        val helperPath = registration.helperPath
        hostTask(host, "Removing from motty-host ...", onError = { push.remove(host.id) }) { client ->
            HostHelper.unpair(client, helperPath, endpoint)
            push.remove(host.id)
            "Push disabled for ${host.label}"
        }
    }

    /** Connects to [host] (asking for a password or a new host key if needed) and runs [task]. */
    private fun hostTask(host: Host, status: String, onError: () -> Unit = {}, task: (SSHClient) -> String) {
        busy[host.id] = status
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val auth = auth(host) ?: return@withContext null
                    val verifier = TofuHostKeyVerifier(knownHosts, ::askHostKey)
                    SshConnector.connect(host.hostname, host.port, host.username, auth, verifier).use(task)
                } catch (e: Exception) {
                    val error = e.message ?: e.javaClass.simpleName
                    push.update(host.id) { it.copy(error = error) }
                    onError()
                    "Failed: $error"
                }
            }
            busy.remove(host.id)
            message?.let(::toast)
        }
    }

    private suspend fun auth(host: Host): SshAuth? = when (host.auth) {
        AuthMethod.KEY -> {
            val keyId = checkNotNull(host.keyId) { "No key selected for this host" }
            SshAuth.PrivateKey(checkNotNull(keyRepository.privateKey(keyId)) { "The host's key was deleted" })
        }
        AuthMethod.PASSWORD -> askPassword(host)?.let { SshAuth.Password(it) }
    }

    private suspend fun askPassword(host: Host): String? {
        val answer = CompletableDeferred<String?>()
        withContext(Dispatchers.Main) {
            passwordAnswer = answer
            passwordPrompt = host
        }
        return answer.await()
    }

    fun answerPassword(password: String?) {
        passwordPrompt = null
        passwordAnswer?.complete(password)
        passwordAnswer = null
    }

    /** Called on the SSH thread; blocks until the user answers. */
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

    fun toast(text: String) = Toast.makeText(getApplication(), text, Toast.LENGTH_LONG).show()

    override fun onCleared() {
        answerPassword(null)
        answerHostKey(false)
    }
}
