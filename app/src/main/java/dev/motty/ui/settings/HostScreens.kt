package dev.motty.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.data.Host
import dev.motty.data.KnownHost
import dev.motty.nav.Route
import dev.motty.ui.common.GroupDivider
import dev.motty.ui.common.MottyScaffold
import dev.motty.ui.common.PreviewTag
import dev.motty.ui.common.SectionHeader
import dev.motty.ui.common.SettingsGroup
import dev.motty.ui.common.SettingsRow
import dev.motty.ui.common.previewToast
import dev.motty.ui.common.toast

/** What can be done with a saved host, from any list that shows hosts. */
class HostActions(
    val connect: (Host) -> Unit,
    val connectWith: (Host, mosh: Boolean) -> Unit,
    val open: (Host) -> Unit,
    val edit: (Host) -> Unit,
    val duplicate: (Host) -> Unit,
    val delete: (Host) -> Unit,
)

fun Host.address(): String = "$username@$hostname:$port"

fun Host.transport(): String = if (useMosh) "Mosh" else "SSH"

/** Settings › Hosts: every saved host; tap opens its page, long-press shows its menu. */
@Composable
fun HostsScreen(hosts: List<Host>, actions: HostActions, onAdd: () -> Unit, onBack: () -> Unit) {
    MottyScaffold(
        Route.Hosts,
        onBack = onBack,
        actions = { IconButton(onClick = onAdd) { Icon(Icons.Filled.Add, contentDescription = "Add host") } },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (hosts.isEmpty()) {
                item {
                    Text(
                        "No hosts yet. Tap + to pair one or add it by hand.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
            items(hosts, key = { it.id }) { host ->
                SettingsGroup(Modifier.padding(vertical = 4.dp)) {
                    HostRow(host, actions, onClick = { actions.open(host) })
                }
            }
        }
    }
}

/** A host with its long-press menu; [onClick] decides what a tap does. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HostRow(host: Host, actions: HostActions, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = { menu = true })
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(host.label, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${host.transport()} · ${host.address()}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Connect") }, onClick = { menu = false; actions.connect(host) })
            DropdownMenuItem(text = { Text("Connect with SSH") }, onClick = { menu = false; actions.connectWith(host, false) })
            DropdownMenuItem(text = { Text("Connect with Mosh") }, onClick = { menu = false; actions.connectWith(host, true) })
            DropdownMenuItem(text = { Text("Host settings") }, onClick = { menu = false; actions.open(host) })
            DropdownMenuItem(
                text = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text("Test connection"); PreviewTag() } },
                onClick = { menu = false; previewToast(context, "test the connection without opening a terminal") },
            )
            DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; actions.edit(host) })
            DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; actions.duplicate(host) })
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                onClick = { menu = false; confirmDelete = true },
            )
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${host.label}?") },
            text = { Text("The host and its settings are removed from this phone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; actions.delete(host) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** A host's page: server, multiplexers, motty-host, routes and the pinned host key. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostPageScreen(
    route: Route.HostPage,
    host: Host,
    knownHost: KnownHost?,
    actions: HostActions,
    onOpen: (Route) -> Unit,
    onPush: () -> Unit,
    onForgetHostKey: (Host) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    MottyScaffold(
        route,
        onBack = onBack,
        title = host.label,
        actions = { TextButton(onClick = { actions.edit(host) }) { Text("Edit") } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader("Server") {
                TextButton(onClick = { previewToast(context, "test the connection") }) { Text("Test") }
            }
            SettingsGroup {
                SettingsRow("${host.address()} · ${host.transport()}", trailing = {
                    Button(onClick = { actions.connect(host) }) { Text("Connect") }
                })
            }

            SectionHeader("Multiplexers") {
                PreviewTag()
                TextButton(onClick = { previewToast(context, "scan the host for tmux and herdr") }) { Text("Rescan") }
            }
            SettingsGroup(footer = "motty finds tmux on connect today; herdr support comes with the herdr integration.") {
                var tmux by remember { mutableStateOf(true) }
                var herdr by remember { mutableStateOf(false) }
                SettingsRow("tmux", subtitle = "Running", trailing = { Switch(tmux, { tmux = it }) })
                GroupDivider()
                SettingsRow("herdr", subtitle = "Not running", trailing = { Switch(herdr, { herdr = it }) })
            }

            SectionHeader("motty-host") { PreviewTag() }
            SettingsGroup {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Everything works", style = MaterialTheme.typography.titleMedium)
                        Text("motty-host 0.1.0 · checked just now", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { previewToast(context, "check motty-host again") }) { Icon(Icons.Filled.Refresh, contentDescription = "Check again") }
                }
                Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Install updates", Modifier.weight(1f))
                    var selected by remember { mutableIntStateOf(1) }
                    val options = listOf("Ask", "Auto", "Off")
                    SingleChoiceSegmentedButtonRow {
                        options.forEachIndexed { index, label ->
                            SegmentedButton(
                                selected = index == selected,
                                onClick = { selected = index },
                                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                            ) { Text(label) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            SettingsGroup {
                SettingsRow("Agents", subtitle = "2 hooked", preview = true, onClick = { onOpen(Route.SettingsPage(Page.HOST_AGENTS)) })
                GroupDivider()
                SettingsRow("Options", preview = true, onClick = { onOpen(Route.SettingsPage(Page.HOST_OPTIONS)) })
                GroupDivider()
                SettingsRow("Doctor", preview = true, onClick = { onOpen(Route.SettingsPage(Page.HOST_DOCTOR)) })
                GroupDivider()
                SettingsRow("Pair this phone", preview = true, onClick = { onOpen(Route.SettingsPage(Page.HOST_PAIRING)) })
                GroupDivider()
                SettingsRow("Push", subtitle = "Enable agent push for this host", onClick = onPush)
            }

            SectionHeader("Routes") { PreviewTag() }
            SettingsGroup(footer = "motty will try local routes first, then your networks.") {
                SettingsRow("${host.hostname}:${host.port}", subtitle = "Direct", trailing = {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
                        Text("In use", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                })
                GroupDivider()
                SettingsRow("Add route", icon = Icons.Filled.Add, titleColor = MaterialTheme.colorScheme.primary, onClick = {
                    previewToast(context, "add another address for this host")
                }, trailing = {})
            }

            SectionHeader("Host key")
            SettingsGroup(footer = knownHost?.let { "Trusted on first connection." } ?: "No key pinned yet; motty asks on the first connection.") {
                if (knownHost != null) {
                    SettingsRow(knownHost.keyType, subtitle = knownHost.fingerprint)
                    GroupDivider()
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("fingerprint", knownHost.fingerprint))
                            toast(context, "Fingerprint copied")
                        }) { Text("Copy") }
                        OutlinedButton(onClick = { onForgetHostKey(host) }) { Text("Forget") }
                    }
                } else {
                    SettingsRow("Not pinned")
                }
            }

            Spacer(Modifier.height(20.dp))
            SettingsGroup {
                SettingsRow("Delete host", titleColor = MaterialTheme.colorScheme.error, onClick = { confirmDelete = true }, trailing = {})
            }
            Spacer(Modifier.height(32.dp))
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${host.label}?") },
            text = { Text("The host and its settings are removed from this phone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; actions.delete(host) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
