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
import dev.motty.data.HomeStyle
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHost
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKey
import dev.motty.data.SshKeyRepository
import dev.motty.data.UiPrefs
import dev.motty.nav.Navigator
import dev.motty.nav.Route
import dev.motty.session.LinkState
import dev.motty.session.SessionController
import dev.motty.session.SessionPickerRequest
import dev.motty.session.SessionTarget
import dev.motty.ssh.HostKeyPrompt
import dev.motty.ssh.SshKeys
import dev.motty.terminal.TerminalSession
import dev.motty.ui.settings.HostActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class MottyViewModel(app: Application) : AndroidViewModel(app) {
    private val hostRepository = HostRepository(app.filesDir)
    private val keyRepository = SshKeyRepository(app.filesDir)
    private val knownHosts = KnownHostRepository(app.filesDir)
    private val prefs = UiPrefs(app)

    val nav = Navigator()

    var hosts by mutableStateOf(hostRepository.all().sortedBy { it.label.lowercase() })
        private set
    var keys by mutableStateOf(keyRepository.all())
        private set

    private var homeStyleState by mutableStateOf(prefs.homeStyle)
    var homeStyle: HomeStyle
        get() = homeStyleState
        set(value) {
            prefs.homeStyle = value
            homeStyleState = value
        }

    /** A host the user tapped while another session is live, waiting for "close and connect". */
    var switchPrompt by mutableStateOf<Host?>(null)
        private set

    // The live session belongs to the process, not to this activity, so it survives the activity.
    private val sessions = SessionController.get(app)
    val session: TerminalSession? get() = sessions.session
    val sessionHost: Host? get() = sessions.host
    val tmuxSession: String? get() = sessions.tmuxSession

    /** The attached tmux or herdr session, or null for a plain shell. */
    val sessionTarget: SessionTarget? get() = sessions.target
    val linkState: LinkState get() = sessions.state
    val connected: Boolean get() = sessions.state == LinkState.CONNECTED
    val passwordPrompt: Host? get() = sessions.passwordPrompt
    val hostKeyPrompt: HostKeyPrompt? get() = sessions.hostKeyPrompt
    val sessionPicker: SessionPickerRequest? get() = sessions.picker

    val hostActions = HostActions(
        connect = ::connect,
        connectWith = { host, mosh -> connect(host.copy(useMosh = mosh)) },
        open = { nav.push(Route.HostPage(it.id)) },
        edit = { nav.push(Route.EditHost(it)) },
        duplicate = ::duplicateHost,
        delete = ::deleteHost,
    )

    init {
        // Show the terminal whenever a session starts (after the password, a deep link or a
        // restore) and take it off the stack when the session closes.
        viewModelScope.launch {
            snapshotFlow { sessions.session }.collect { live ->
                if (live != null) nav.bringToFront(Route.Terminal) else nav.remove(Route.Terminal)
            }
        }
    }

    fun host(id: String): Host? = hosts.firstOrNull { it.id == id }

    fun knownHost(host: Host): KnownHost? = knownHosts.find(KnownHostRepository.address(host.hostname, host.port))

    fun saveHost(host: Host) {
        hostRepository.save(host)
        refreshHosts()
        nav.pop()
    }

    fun deleteHost(host: Host) {
        hostRepository.delete(host.id)
        refreshHosts()
        nav.stack.removeAll { (it is Route.EditHost && it.host?.id == host.id) || (it is Route.HostPage && it.hostId == host.id) }
    }

    private fun duplicateHost(host: Host) {
        hostRepository.save(host.copy(id = UUID.randomUUID().toString(), name = "${host.label} copy"))
        refreshHosts()
        toast("Duplicated ${host.label}")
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
     * Opens `motty://connect?host=<Host.id>[&tmux=<session>]` or
     * `motty://connect?host=<Host.id>&herdr=<session>[&workspace=<id>][&tab=<id>][&pane=<id>]`,
     * the deep link that notifications use. With a session it attaches that session directly,
     * without the picker; herdr focuses the workspace, tab or agent pane first. The back stack
     * becomes Home plus the terminal.
     */
    fun openLink(uri: Uri) {
        if (uri.scheme != "motty" || uri.host != "connect") return
        val host = hosts.firstOrNull { it.id == uri.getQueryParameter("host") } ?: return
        nav.home()
        sessions.connect(host, linkTarget(uri))
        if (session != null) nav.bringToFront(Route.Terminal)
    }

    private fun linkTarget(uri: Uri): SessionTarget? {
        uri.getQueryParameter("tmux")?.let { return SessionTarget.Tmux(it) }
        val herdr = uri.getQueryParameter("herdr") ?: return null
        return SessionTarget.Herdr(
            herdr,
            workspace = uri.getQueryParameter("workspace"),
            tab = uri.getQueryParameter("tab"),
            pane = uri.getQueryParameter("pane"),
        )
    }

    /**
     * Opens a terminal on [host]. The live session on the same host is simply shown again; one
     * on another host is only closed after the user agrees.
     */
    fun connect(host: Host) {
        nav.sheet = null
        val live = sessionHost
        if (session != null && live != null) {
            if (live.id == host.id && live.useMosh == host.useMosh) {
                nav.bringToFront(Route.Terminal)
            } else {
                switchPrompt = host
            }
            return
        }
        sessions.connect(host)
    }

    fun answerSwitch(confirm: Boolean) {
        val host = switchPrompt ?: return
        switchPrompt = null
        if (confirm) sessions.connect(host)
    }

    fun answerPassword(password: String?) = sessions.answerPassword(password)

    fun answerHostKey(trust: Boolean) = sessions.answerHostKey(trust)

    fun answerPicker(choice: SessionTarget?) = sessions.answerPicker(choice)

    /** After the app was killed, attaches the tmux or herdr session that was live, if any. */
    fun restoreLastSession() = sessions.restore()

    /** The app is visible again: retry a lost connection right away. */
    fun onForeground() = sessions.retryNow()

    /** Leaves the terminal open in the background and goes Home, where it waits as a card. */
    fun minimize() = nav.home()

    fun disconnect() {
        sessions.disconnect()
        nav.remove(Route.Terminal)
    }

    fun toast(text: String) = Toast.makeText(getApplication(), text, Toast.LENGTH_SHORT).show()
}
