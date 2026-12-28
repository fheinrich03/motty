package dev.motty

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKey
import dev.motty.data.SshKeyRepository
import dev.motty.session.LinkState
import dev.motty.session.SessionController
import dev.motty.ssh.HostKeyPrompt
import dev.motty.ssh.SshKeys
import dev.motty.terminal.TerminalSession
import dev.motty.tmux.TmuxPickerRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

    // The live session belongs to the process, not to this activity, so it survives the activity.
    private val sessions = SessionController.get(app)
    val session: TerminalSession? get() = sessions.session
    val sessionHost: Host? get() = sessions.host
    val connected: Boolean get() = sessions.state == LinkState.CONNECTED
    val passwordPrompt: Host? get() = sessions.passwordPrompt
    val hostKeyPrompt: HostKeyPrompt? get() = sessions.hostKeyPrompt
    val tmuxPicker: TmuxPickerRequest? get() = sessions.tmuxPicker

    init {
        // Show the terminal whenever a session starts: after the password, a deep link or a restore.
        viewModelScope.launch {
            snapshotFlow { sessions.session }.collect { if (it != null) screen = Screen.Terminal }
        }
    }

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

    fun importKey(name: String, privateKey: String, passphrase: String?) = keyTask("Key imported") {
        val pair = SshKeys.import(privateKey, comment(name), passphrase)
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
     * use. With `tmux` it attaches that tmux session directly, without the picker.
     */
    fun openLink(uri: Uri) {
        if (uri.scheme != "motty" || uri.host != "connect") return
        val host = hosts.firstOrNull { it.id == uri.getQueryParameter("host") } ?: return
        sessions.connect(host, uri.getQueryParameter("tmux"))
        if (session != null) screen = Screen.Terminal
    }

    fun connect(host: Host) = sessions.connect(host)

    fun answerPassword(password: String?) = sessions.answerPassword(password)

    fun answerHostKey(trust: Boolean) = sessions.answerHostKey(trust)

    fun answerTmux(name: String?) = sessions.answerTmux(name)

    /** After the app was killed, attaches the tmux session that was live, if any. */
    fun restoreLastSession() = sessions.restore()

    /** The app is visible again: retry a lost connection right away. */
    fun onForeground() = sessions.retryNow()

    fun disconnect() {
        sessions.disconnect()
        screen = Screen.Hosts
    }

    private fun toast(text: String) = Toast.makeText(getApplication(), text, Toast.LENGTH_SHORT).show()
}
