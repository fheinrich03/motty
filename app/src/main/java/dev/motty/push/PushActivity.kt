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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.ui.HostKeyDialog
import dev.motty.ui.PasswordDialog
import dev.motty.ui.design.MottyTheme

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PushScreen(
    model: PushViewModel,
    onEnable: (Host) -> Unit,
    onCopyEndpoint: (String) -> Unit,
    onGetDistributor: () -> Unit,
    onBack: () -> Unit,
) {
    val registrations by model.push.registrations.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Push") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Card(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "When an agent in tmux finishes or needs you, motty-host on the host sends a wake-up " +
                                "signal without content through ntfy. motty then asks the host over SSH what happened. " +
                                "Install motty-host on the host first: motty-host install (see host/README.md).",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (model.distributors.isEmpty()) {
                            Text(
                                "No push service found. Install the ntfy app (F-Droid or Google Play), then come back.",
                                color = MaterialTheme.colorScheme.error,
                            )
                            OutlinedButton(onClick = onGetDistributor) { Text("Get ntfy") }
                        } else {
                            Text("Push service: ${model.distributors.joinToString()}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (model.hosts.isEmpty()) {
                item { Text("Add a host first.", Modifier.padding(16.dp)) }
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
                HorizontalDivider()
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
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(host.label, style = MaterialTheme.typography.titleMedium)
        Text("${host.username}@${host.hostname}:${host.port}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        val state = when {
            busy != null -> busy
            registration == null -> "Off"
            registration.isPaired -> "On" + (registration.helperPath?.let { " · $it" } ?: "")
            registration.endpoint == null -> "Waiting for the push service"
            else -> "Not paired with motty-host yet"
        }
        Text(state, style = MaterialTheme.typography.bodyMedium)
        registration?.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (host.auth != AuthMethod.KEY) {
            Text(
                "Password login: notifications open the host but cannot show details. Use a key for this host to see them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (registration == null || !registration.isPaired) {
                OutlinedButton(onClick = onEnable, enabled = canEnable && busy == null) { Text(if (registration == null) "Enable" else "Pair again") }
            }
            if (registration != null) {
                if (registration.isPaired) OutlinedButton(onClick = onTest, enabled = busy == null) { Text("Test") }
                OutlinedButton(onClick = onDisable, enabled = busy == null) { Text("Disable") }
            }
        }
        registration?.endpoint?.let { endpoint ->
            TextButton(onClick = { onCopyEndpoint(endpoint) }) { Text("Copy pair command for manual setup") }
        }
    }
}
