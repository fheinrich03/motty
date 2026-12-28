package dev.motty

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.motty.session.RequestNotificationPermission
import dev.motty.tmux.TmuxPickerDialog
import dev.motty.ui.HostEditScreen
import dev.motty.ui.HostKeyDialog
import dev.motty.ui.HostListScreen
import dev.motty.ui.KeysScreen
import dev.motty.ui.PasswordDialog
import dev.motty.ui.TerminalScreen
import dev.motty.ui.theme.MottyTheme

class MainActivity : ComponentActivity() {
    private val model: MottyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        // After an app kill, re-attach the tmux session that was live; no-op if one is open.
        model.restoreLastSession()
        setContent {
            MottyTheme {
                MottyApp(model)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.onForeground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.data?.let { model.openLink(it) }
    }
}

@Composable
private fun MottyApp(model: MottyViewModel) {
    when (val screen = model.screen) {
        Screen.Hosts -> HostListScreen(
            hosts = model.hosts,
            onConnect = model::connect,
            onEdit = { model.screen = Screen.EditHost(it) },
            onAdd = { model.screen = Screen.EditHost(null) },
            onKeys = { model.screen = Screen.Keys },
        )
        is Screen.EditHost -> HostEditScreen(
            host = screen.host,
            keys = model.keys,
            onSave = model::saveHost,
            onDelete = model::deleteHost,
            onForgetHostKey = model::forgetHostKey,
            onManageKeys = { model.screen = Screen.Keys },
            onBack = { model.screen = Screen.Hosts },
        )
        Screen.Keys -> KeysScreen(
            keys = model.keys,
            onGenerate = model::generateKey,
            onImport = model::importKey,
            onDelete = model::deleteKey,
            onBack = { model.screen = Screen.Hosts },
        )
        Screen.Terminal -> {
            val session = model.session
            if (session == null) {
                LaunchedEffect(Unit) { model.screen = Screen.Hosts }
            } else {
                TerminalScreen(
                    session = session,
                    title = model.sessionHost?.label.orEmpty(),
                    connected = model.connected,
                    onDisconnect = model::disconnect,
                )
            }
        }
    }
    model.passwordPrompt?.let { host -> PasswordDialog(host, model::answerPassword) }
    model.hostKeyPrompt?.let { prompt -> HostKeyDialog(prompt, model::answerHostKey) }
    model.tmuxPicker?.let { request -> TmuxPickerDialog(request, model::answerTmux) }
    if (model.session != null) RequestNotificationPermission()
}
