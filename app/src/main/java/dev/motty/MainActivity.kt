package dev.motty

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import dev.motty.data.AppSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import dev.motty.ui.design.enableMottyEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.motty.agents.LiveAgentSource
import dev.motty.input.InputSettingsStore
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.push.PushActivity
import dev.motty.session.RequestNotificationPermission
import dev.motty.session.SessionPickerDialog
import dev.motty.ui.AboutActivity
import dev.motty.ui.HostEditScreen
import dev.motty.ui.HostKeyDialog
import dev.motty.ui.InputSettingsScreen
import dev.motty.ui.KeysScreen
import dev.motty.ui.PairHostScreen
import dev.motty.ui.PasswordDialog
import dev.motty.jump.JumpDialog
import dev.motty.jump.LocalJumpToSession
import dev.motty.ui.SheetHost
import dev.motty.ui.TerminalScreen
import dev.motty.ui.agents.ChatActions
import dev.motty.ui.agents.ChatScreen
import dev.motty.ui.agents.ChiefScreen
import dev.motty.ui.agents.InboxScreen
import dev.motty.ui.agents.LiveChatScreen
import dev.motty.ui.code.CodePanelScreen
import dev.motty.ui.code.DiffFileScreen
import dev.motty.ui.code.FileSourceScreen
import dev.motty.ui.home.HomeScreen
import dev.motty.ui.home.openAgent
import dev.motty.ui.home.openAgentTerminal
import dev.motty.ui.home.openSession
import dev.motty.ui.home.spaceMenuActions
import dev.motty.ui.home.target
import dev.motty.ui.preview.BrowserScreen
import dev.motty.ui.settings.HomeSettingsScreen
import dev.motty.ui.settings.HostPageScreen
import dev.motty.ui.settings.HostsScreen
import dev.motty.ui.settings.PageActions
import dev.motty.ui.settings.SettingsPageScreen
import dev.motty.ui.settings.SettingsScreen
import dev.motty.ui.settings.ThemeScreen
import dev.motty.ui.settings.TransferScreen
import dev.motty.ui.settings.UpdatesScreen
import dev.motty.update.Updater
import dev.motty.ui.settings.transport
import dev.motty.ui.terminal.LiveTarget
import dev.motty.ui.terminal.SessionSidebar
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.MottyDialog
import dev.motty.ui.design.MottyTheme
import dev.motty.ui.design.popoverBackdrop
import dev.motty.ui.design.toast

class MainActivity : ComponentActivity() {
    private val model: MottyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableMottyEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        // After an app kill, re-attach the tmux session that was live; no-op if one is open.
        if (AppSettings.reopenOnStart.value) model.restoreLastSession()
        setContent {
            MottyTheme {
                MottyApp(model)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.onForeground()
        LiveAgentSource.get(this).refresh()
        // Back from Android's "Install unknown apps" page: continue a waiting update.
        Updater.resumeAfterPermission(this)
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

    override fun openSheet(sheet: Sheet) {
        model.nav.sheet = sheet
    }

    override fun openPush() = context.startActivity(PushActivity.intent(context))

    override fun openAbout() = context.startActivity(AboutActivity.intent(context))

    override fun openUrl(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    override fun copyDiagnostics() {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        val info = "motty $version\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n${Build.MANUFACTURER} ${Build.MODEL}"
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("motty diagnostics", info))
        toast("Diagnostic info copied")
    }

    override fun toast(text: String) = dev.motty.ui.design.toast(context, text)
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
    CompositionLocalProvider(LocalJumpToSession provides { nav.jumpOpen = true }) {
        Box(Modifier.fillMaxSize().popoverBackdrop()) {
            saveable.SaveableStateProvider(route.toString()) {
                RouteContent(model, route, actions)
            }
        }
    }
    SheetHost(model)
    if (nav.jumpOpen) JumpDialog(model)
    model.passwordPrompt?.let { host -> PasswordDialog(host, model::answerPassword) }
    model.hostKeyPrompt?.let { prompt -> HostKeyDialog(prompt, model::answerHostKey) }
    model.sessionPicker?.let { request -> SessionPickerDialog(request, model::answerPicker) }
    model.switchPrompt?.let { host ->
        MottyDialog(
            title = "Connect to ${host.label}?",
            onDismissRequest = { model.answerSwitch(false) },
            confirm = DialogAction("Close and connect") { model.answerSwitch(true) },
            dismiss = DialogAction("Cancel") { model.answerSwitch(false) },
        ) {
            DialogText("motty keeps one terminal open. The session on ${model.sessionHost?.label.orEmpty()} closes; its tmux session keeps running on the host.")
        }
    }
    if (model.session != null) RequestNotificationPermission()
}

private fun chatActions(model: MottyViewModel) = ChatActions(
    back = { model.nav.pop() },
    open = model.nav::push,
    webServers = { model.nav.sheet = Sheet.Preview },
    history = { model.nav.sheet = Sheet.History },
    terminal = if (model.session != null) {
        {
            // Asked for the terminal: show it even where Show as Chat would open Chat View.
            model.showChat(false)
            model.nav.bringToFront(Route.Terminal)
        }
    } else {
        null
    },
)

@Composable
private fun RouteContent(model: MottyViewModel, route: Route, actions: PageActions) {
    val nav = model.nav
    val context = LocalContext.current
    val back: () -> Unit = { nav.pop() }
    when (route) {
        Route.Home -> HomeScreen(model)
        Route.Terminal -> {
            val session = model.session
            val host = model.sessionHost
            val chatTarget = model.sessionChatTarget
            // Chat View opens the sidebar from its top bar; the terminal keeps its own state for refocusing.
            var chatSidebarOpen by rememberSaveable { mutableStateOf(false) }
            // Kept here so the key bar and the keyboard look the same after a round trip through Chat View.
            val toolbarScroll = rememberScrollState()
            var cameFromChat by remember { mutableStateOf(false) }
            val sessionSidebar: @Composable (onClose: () -> Unit) -> Unit = { close ->
                SessionSidebar(
                    live = LiveTarget(host?.label.orEmpty(), model.sessionTarget, model.connected),
                    onClose = close,
                    onOpenAgent = { openAgentTerminal(model, context, it) },
                    onOpenSpace = { space -> openSession(model, context, space.host, space.target()) },
                    onOpenHerdr = { space, target -> openSession(model, context, space.host, target) },
                    menu = spaceMenuActions(model, context),
                )
            }
            when {
                session == null -> LaunchedEffect(Unit) { nav.remove(Route.Terminal) }
                model.showingChat && chatTarget != null -> {
                    BackHandler(onBack = model::minimize)
                    SideEffect { cameFromChat = true }
                    Box(Modifier.fillMaxSize()) {
                        LiveChatScreen(
                            chatTarget,
                            ChatActions(
                                back = model::minimize,
                                open = nav::push,
                                webServers = { nav.sheet = Sheet.Preview },
                                terminal = { model.showChat(false) },
                                sessions = { chatSidebarOpen = true },
                                history = { nav.sheet = Sheet.History },
                            ),
                        )
                        if (chatSidebarOpen) sessionSidebar { chatSidebarOpen = false }
                    }
                }
                else -> TerminalScreen(
                    session = session,
                    title = host?.label.orEmpty(),
                    connected = model.connected,
                    onDisconnect = model::disconnect,
                    onMinimize = model::minimize,
                    subtitle = model.sessionTarget?.label,
                    transport = host?.transport() ?: "SSH",
                    onOpenCode = { nav.push(Route.Code()) },
                    onOpenPreview = { nav.sheet = Sheet.Preview },
                    onOpenChat = if (model.canShowChat) ({ model.showChat(true) }) else null,
                    onOpenHistory = { nav.sheet = Sheet.History },
                    sidebar = sessionSidebar,
                    toolbarScroll = toolbarScroll,
                    showKeyboardOnOpen = !cameFromChat,
                )
            }
        }
        Route.Settings -> SettingsScreen(
            hostCount = model.hosts.size,
            keyCount = model.keys.size,
            onOpen = nav::push,
            onBack = back,
            startValue = model.homeView.label,
        )
        Route.Hosts -> HostsScreen(model.hosts, model.hostActions, onAdd = { nav.sheet = Sheet.NewHost }, onBack = back)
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
        Route.PairHost -> PairHostScreen(
            state = model.pairing,
            onCode = model::pair,
            onConnect = model::connect,
            onReset = model::resetPairing,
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
        Route.HomeSettings -> HomeSettingsScreen(onBack = back)
        Route.Updates -> UpdatesScreen(onBack = back)
        Route.Transfer -> TransferScreen(onImported = model::reloadAfterImport, onBack = back)
        is Route.ThemePicker -> ThemeScreen(route, onBack = back)
        is Route.SettingsPage -> SettingsPageScreen(route, actions, onBack = back)
        Route.Inbox -> InboxScreen(
            onOpen = { openAgent(model, context, it) },
            onTerminal = { openAgentTerminal(model, context, it) },
            onBack = back,
        )
        is Route.Chat -> {
            val target = route.target
            if (target != null) LiveChatScreen(target, chatActions(model)) else ChatScreen(route, chatActions(model))
        }
        Route.Chief -> ChiefScreen(chatActions(model))
        is Route.Code -> CodePanelScreen(route, onOpen = nav::push, onBack = back)
        is Route.DiffFile -> DiffFileScreen(route, onBack = back)
        is Route.FileSource -> FileSourceScreen(route, onBack = back)
        is Route.Browser -> BrowserScreen(route, onClose = back)
    }
}
