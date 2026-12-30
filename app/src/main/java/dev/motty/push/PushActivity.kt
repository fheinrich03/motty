package dev.motty.push

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import dev.motty.ui.design.enableMottyEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.ui.HostKeyDialog
import dev.motty.ui.PasswordDialog
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyTheme
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.SmallButton
import dev.motty.ui.design.StatusDot
import dev.motty.ui.design.Text
import dev.motty.ui.design.TextAction

/** Push setup: enable agent notifications per host. Opened from Settings. */
class PushActivity : ComponentActivity() {
    private val model: PushViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableMottyEdgeToEdge()
        setContent {
            MottyTheme {
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                PushScreen(
                    model = model,
                    onEnable = { host ->
                        if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        model.enable(this@PushActivity, host)
                    },
                    onCopyEndpoint = ::copyEndpoint,
                    onGetDistributor = { startActivity(Intent(Intent.ACTION_VIEW, NTFY_URL.toUri())) },
                    onBack = ::finish,
                )
                model.passwordPrompt?.let { PasswordDialog(it, model::answerPassword) }
                model.hostKeyPrompt?.let { HostKeyDialog(it, model::answerHostKey) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The user may have installed the ntfy app meanwhile.
        model.refreshDistributors()
    }

    private fun copyEndpoint(endpoint: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("motty-host pair", "motty-host pair ${HostHelper.quote(endpoint)}"))
        model.toast("Copied: motty-host pair <endpoint>")
    }

    companion object {
        // ntfy's page on its Android app, with F-Droid and Google Play links.
        private const val NTFY_URL = "https://docs.ntfy.sh/subscribe/phone/"

        fun intent(context: Context) = Intent(context, PushActivity::class.java)
    }
}

@Composable
private fun PushScreen(
    model: PushViewModel,
    onEnable: (Host) -> Unit,
    onCopyEndpoint: (String) -> Unit,
    onGetDistributor: () -> Unit,
    onBack: () -> Unit,
) {
    val registrations by model.push.registrations.collectAsState()
    PageScaffold("Agent push", onBack = onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                CardGroup(Modifier.padding(top = 8.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "When an agent in tmux finishes or needs you, motty-host on the host sends a wake-up " +
                                "signal without content through ntfy. motty then asks the host over SSH what happened. " +
                                "Install motty-host on the host first: motty-host install (see host/README.md).",
                            style = MottyType.rowSubtitle,
                            color = MottyColors.textSecondary,
                        )
                        if (model.distributors.isEmpty()) {
                            Text(
                                "No push service found. Install the ntfy app (F-Droid or Google Play), then come back.",
                                style = MottyType.rowSubtitle,
                                color = MottyColors.destructive,
                            )
                            SmallButton("Get ntfy", onGetDistributor)
                        } else {
                            MetaText("Push service: ${model.distributors.joinToString()}")
                        }
                    }
                }
            }
            item { SectionLabel("Hosts") }
            if (model.hosts.isEmpty()) {
                item { Text("Add a host first.", style = MottyType.rowSubtitle, color = MottyColors.textSecondary, modifier = Modifier.padding(horizontal = 20.dp)) }
            }
            items(model.hosts, key = { it.id }) { host ->
                HostPushRow(
                    host = host,
                    registration = registrations[host.id],
                    busy = model.busy[host.id],
                    canEnable = model.distributors.isNotEmpty(),
                    onEnable = { onEnable(host) },
                    onDisable = { model.disable(host) },
                    onTest = { model.test(host) },
                    onCopyEndpoint = onCopyEndpoint,
                )
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun HostPushRow(
    host: Host,
    registration: PushRegistration?,
    busy: String?,
    canEnable: Boolean,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onTest: () -> Unit,
    onCopyEndpoint: (String) -> Unit,
) {
    CardGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(host.label, style = MottyType.rowTitle, color = MottyColors.text, modifier = Modifier.weight(1f))
                StatusDot(if (registration?.isPaired == true) MottyColors.ok else MottyColors.idle)
            }
            MetaText("${host.username}@${host.hostname}:${host.port}")
            val state = when {
                busy != null -> busy
                registration == null -> "Off"
                registration.isPaired -> "On" + (registration.helperPath?.let { " · $it" } ?: "")
                registration.endpoint == null -> "Waiting for the push service"
                else -> "Not paired with motty-host yet"
            }
            Text(state, style = MottyType.rowSubtitle, color = MottyColors.text)
            registration?.error?.let { Text(it, style = MottyType.rowSubtitle, color = MottyColors.destructive) }
            if (host.auth != AuthMethod.KEY) {
                Text(
                    "Password login: notifications open the host but cannot show details. Use a key for this host to see them.",
                    style = MottyType.rowSubtitle,
                    color = MottyColors.textSecondary,
                )
            }
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (registration == null || !registration.isPaired) {
                    SmallButton(if (registration == null) "Enable" else "Pair again", onEnable, enabled = canEnable && busy == null)
                }
                if (registration != null) {
                    if (registration.isPaired) SmallButton("Test", onTest, enabled = busy == null)
                    SmallButton("Disable", onDisable, enabled = busy == null, contentColor = MottyColors.destructive)
                }
            }
            registration?.endpoint?.let { endpoint ->
                TextAction("Copy pair command for manual setup", { onCopyEndpoint(endpoint) })
            }
        }
    }
}
