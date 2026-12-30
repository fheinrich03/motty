package dev.motty

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalContext
import dev.motty.input.InputSettingsStore
import dev.motty.nav.Route
import dev.motty.push.PushActivity
import dev.motty.session.RequestNotificationPermission
import dev.motty.tmux.TmuxPickerDialog
import dev.motty.ui.AboutActivity
import dev.motty.ui.HostEditScreen
import dev.motty.ui.HostKeyDialog
import dev.motty.ui.InputSettingsScreen
import dev.motty.ui.KeysScreen
import dev.motty.ui.PasswordDialog
import dev.motty.ui.SheetHost
import dev.motty.ui.TerminalScreen
import dev.motty.ui.home.HomeScreen
import dev.motty.ui.placeholder.ComingScreen
import dev.motty.ui.settings.HomeSettingsScreen
import dev.motty.ui.settings.HostPageScreen
import dev.motty.ui.settings.HostsScreen
import dev.motty.ui.settings.PageActions
import dev.motty.ui.settings.SettingsPageScreen
import dev.motty.ui.settings.SettingsScreen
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

private fun pageActions(model: MottyViewModel, context: Context) = object : PageActions {
    override fun open(route: Route) = model.nav.push(route)

    override fun openPush() = context.startActivity(PushActivity.intent(context))

    override fun openAbout() = context.startActivity(AboutActivity.intent(context))

    override fun toast(text: String) = dev.motty.ui.common.toast(context, text)
}

@Composable
fun MottyApp(model: MottyViewModel) {
    val nav = model.nav
    val context = LocalContext.current
    val actions = pageActions(model, context)
    // Keeps scroll positions and typed text of screens further down the stack.
    val saveable = rememberSaveableStateHolder()
    BackHandler(enabled = nav.canPop) { nav.pop() }
    val route = nav.current
    saveable.SaveableStateProvider(route.toString()) {
        RouteContent(model, route, actions)
    }
    SheetHost(model)
    model.passwordPrompt?.let { host -> PasswordDialog(host, model::answerPassword) }
    model.hostKeyPrompt?.let { prompt -> HostKeyDialog(prompt, model::answerHostKey) }
    model.tmuxPicker?.let { request -> TmuxPickerDialog(request, model::answerTmux) }
    model.switchPrompt?.let { host ->
        AlertDialog(
            onDismissRequest = { model.answerSwitch(false) },
            title = { Text("Connect to ${host.label}?") },
            text = { Text("motty keeps one terminal open. The session on ${model.sessionHost?.label.orEmpty()} closes; its tmux session keeps running on the host.") },
            confirmButton = { TextButton(onClick = { model.answerSwitch(true) }) { Text("Close and connect") } },
            dismissButton = { TextButton(onClick = { model.answerSwitch(false) }) { Text("Cancel") } },
        )
    }
    if (model.session != null) RequestNotificationPermission()
}

@Composable
private fun RouteContent(model: MottyViewModel, route: Route, actions: PageActions) {
    val nav = model.nav
    val context = LocalContext.current
    val back: () -> Unit = { nav.pop() }
    when (route) {
        Route.Home -> HomeScreen(model)
        Route.Terminal -> {
            val session = model.session
            if (session == null) {
                LaunchedEffect(Unit) { nav.remove(Route.Terminal) }
            } else {
                TerminalScreen(
                    session = session,
                    title = model.sessionHost?.label.orEmpty(),
                    connected = model.connected,
                    onDisconnect = model::disconnect,
                    onMinimize = model::minimize,
                )
            }
        }
        Route.Settings -> SettingsScreen(
            hostCount = model.hosts.size,
            keyCount = model.keys.size,
            onOpen = nav::push,
            onPush = actions::openPush,
            onAbout = actions::openAbout,
            onBack = back,
        )
        Route.Hosts -> HostsScreen(model.hosts, model.hostActions, onAdd = { nav.sheet = dev.motty.nav.Sheet.NewHost }, onBack = back)
        is Route.HostPage -> {
            val host = model.host(route.hostId)
            if (host == null) {
                LaunchedEffect(route) { nav.remove(route) }
            } else {
                HostPageScreen(
                    route = route,
                    host = host,
                    knownHost = model.knownHost(host),
                    actions = model.hostActions,
                    onOpen = nav::push,
                    onPush = actions::openPush,
                    onForgetHostKey = model::forgetHostKey,
                    onBack = back,
                )
            }
        }
        is Route.EditHost -> HostEditScreen(
            host = route.host,
            keys = model.keys,
            onSave = model::saveHost,
            onDelete = model::deleteHost,
            onForgetHostKey = model::forgetHostKey,
            onManageKeys = { nav.push(Route.Keys) },
            onBack = back,
        )
        Route.Keys -> KeysScreen(
            keys = model.keys,
            onGenerate = model::generateKey,
            onImport = model::importKey,
            onDelete = model::deleteKey,
            onBack = back,
        )
        Route.Toolbar -> {
            val store = InputSettingsStore.get(context)
            InputSettingsScreen(settings = store.settings, onChange = store::update, onClose = back)
        }
        Route.HomeSettings -> HomeSettingsScreen(style = model.homeStyle, onStyle = { model.homeStyle = it }, onBack = back)
        is Route.SettingsPage -> SettingsPageScreen(route, actions, onBack = back)
        Route.Inbox,
        is Route.AgentDetail,
        is Route.Chat,
        Route.Chief,
        is Route.Code,
        is Route.DiffFile,
        is Route.FileSource,
        is Route.Browser,
        -> ComingScreen(route, onBack = back)
    }
}
