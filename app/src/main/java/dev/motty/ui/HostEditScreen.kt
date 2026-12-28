package dev.motty.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.SshKey

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostEditScreen(
    host: Host?,
    keys: List<SshKey>,
    onSave: (Host) -> Unit,
    onDelete: (Host) -> Unit,
    onForgetHostKey: (Host) -> Unit,
    onManageKeys: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var name by rememberSaveable { mutableStateOf(host?.name.orEmpty()) }
    var hostname by rememberSaveable { mutableStateOf(host?.hostname.orEmpty()) }
    var port by rememberSaveable { mutableStateOf((host?.port ?: 22).toString()) }
    var username by rememberSaveable { mutableStateOf(host?.username.orEmpty()) }
    var auth by rememberSaveable { mutableStateOf(host?.auth ?: AuthMethod.PASSWORD) }
    var keyId by rememberSaveable { mutableStateOf(host?.keyId ?: keys.firstOrNull()?.id) }
    var useMosh by rememberSaveable { mutableStateOf(host?.useMosh ?: false) }

    val portNumber = port.toIntOrNull()
    val valid = hostname.isNotBlank() && username.isNotBlank() && portNumber != null && portNumber in 1..65535 &&
        (auth == AuthMethod.PASSWORD || keys.any { it.id == keyId })

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (host == null) "Add host" else "Edit host") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
                actions = {
                    TextButton(
                        enabled = valid,
                        onClick = {
                            val base = host ?: Host(name = "", hostname = "", username = "")
                            onSave(
                                base.copy(
                                    name = name.trim(),
                                    hostname = hostname.trim(),
                                    port = portNumber ?: 22,
                                    username = username.trim(),
                                    auth = auth,
                                    keyId = if (auth == AuthMethod.KEY) keyId else null,
                                    useMosh = useMosh,
                                ),
                            )
                        },
                    ) { Text("Save") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name (optional)") }, singleLine = true)
            OutlinedTextField(
                hostname, { hostname = it }, Modifier.fillMaxWidth(),
                label = { Text("Host") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(
                port, { port = it.filter(Char::isDigit) }, Modifier.fillMaxWidth(),
                label = { Text("Port") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text("User") }, singleLine = true)

            Text("Authentication", style = MaterialTheme.typography.titleSmall)
            Choice("Password (asked on connect)", auth == AuthMethod.PASSWORD) { auth = AuthMethod.PASSWORD }
            Choice("SSH key", auth == AuthMethod.KEY) { auth = AuthMethod.KEY }
            if (auth == AuthMethod.KEY) {
                if (keys.isEmpty()) {
                    Text("No keys yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                keys.forEach { key ->
                    Choice(key.name, keyId == key.id, Modifier.padding(start = 24.dp)) { keyId = key.id }
                }
                OutlinedButton(onClick = onManageKeys) { Text("Manage keys") }
            }

            MoshSwitch(useMosh) { useMosh = it }

            if (host != null) {
                OutlinedButton(onClick = { onForgetHostKey(host) }) { Text("Forget saved host key") }
                Button(onClick = { onDelete(host) }) { Text("Delete host") }
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, modifier: Modifier = Modifier, onSelect: () -> Unit) {
    Row(
        modifier.fillMaxWidth().selectable(selected = selected, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun MoshSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Use Mosh", style = MaterialTheme.typography.titleSmall)
            Text(
                "Survives network changes and sleep. Needs mosh-server on the host and open UDP ports 60000-61000.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
    }
}
