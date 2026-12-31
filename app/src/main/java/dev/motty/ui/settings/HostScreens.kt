package dev.motty.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.motty.data.Host
import dev.motty.data.KnownHost
import dev.motty.nav.Route
import dev.motty.ui.design.AccentSwitch
import dev.motty.ui.design.Badge
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.DialogAction
import dev.motty.ui.design.DialogText
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.Icon
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyDialog
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.SmallButton
import dev.motty.ui.design.Text
import dev.motty.ui.design.TextAction
import dev.motty.ui.design.previewToast
import dev.motty.ui.design.toast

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

/** Settings › Hosts: every saved host in one card; tap opens its page, long-press shows its menu. */
@Composable
fun HostsScreen(hosts: List<Host>, actions: HostActions, onAdd: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    PageScaffold(
        Route.Hosts.title,
        onBack = onBack,
        actions = { HeaderIconButton(Icons.Outlined.Add, "Add host", onAdd) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (hosts.isEmpty()) {
                item {
                    Footnote("No hosts yet. Tap + to pair one or add it by hand.", Modifier.padding(24.dp))
                }
            } else {
                item {
                    SectionLabel("Saved hosts") {
                        TextAction("Test all", { previewToast(context, "test every host's connection") })
                    }
                    CardGroup(footer = "Agents on hosts with motty-host show up on Home.") {
                        hosts.forEachIndexed { index, host ->
                            if (index > 0) RowDivider()
                            HostRow(host, actions, onClick = { actions.open(host) })
                        }
                    }
                }
            }
        }
    }
}

/** A host with its long-press menu; [onClick] decides what a tap does. */
@Composable
fun HostRow(host: Host, actions: HostActions, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Box(modifier) {
        ListRow(
            host.label,
            icon = Icons.Outlined.Dns,
            iconTint = MottyColors.host(host.label),
            subtitle = "${host.username}@${host.hostname} · ${host.transport()}",
            subtitleMono = true,
            onClick = onClick,
            onLongClick = { menu = true },
        )
        PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
            PopoverItem("Connect", { menu = false; actions.connect(host) }, Icons.Outlined.Terminal)
            PopoverItem("Connect with SSH", { menu = false; actions.connectWith(host, false) })
            PopoverItem("Connect with Mosh", { menu = false; actions.connectWith(host, true) })
            PopoverGap()
            PopoverItem("Host settings", { menu = false; actions.open(host) }, Icons.Outlined.Settings)
            PopoverItem("Test connection", { menu = false; previewToast(context, "test the connection without opening a terminal") }, Icons.Outlined.NetworkCheck)
            PopoverItem("Edit", { menu = false; actions.edit(host) }, Icons.Outlined.Edit)
            PopoverItem("Duplicate", { menu = false; actions.duplicate(host) }, Icons.Outlined.ContentCopy)
            PopoverGap()
            PopoverItem("Delete", { menu = false; confirmDelete = true }, Icons.Filled.Close, destructive = true)
        }
    }
    if (confirmDelete) DeleteHostDialog(host, onConfirm = { confirmDelete = false; actions.delete(host) }, onDismiss = { confirmDelete = false })
}

@Composable
private fun DeleteHostDialog(host: Host, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    MottyDialog(
        title = "Delete ${host.label}?",
        onDismissRequest = onDismiss,
        confirm = DialogAction("Delete", destructive = true, onClick = onConfirm),
        dismiss = DialogAction("Cancel", onClick = onDismiss),
    ) {
        DialogText("The host and its settings are removed from this phone.")
    }
}

/** A host's page: server, multiplexers, motty-host, routes and the pinned host key. */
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
    PageScaffold(
        host.label,
        onBack = onBack,
        actions = { TextAction("Edit", { actions.edit(host) }) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionLabel("Server") {
                TextAction("Test", { previewToast(context, "test the connection") })
            }
            CardGroup {
                ListRow(
                    "${host.address()} · ${host.transport()}",
                    trailing = { SmallButton("Connect", { actions.connect(host) }) },
                )
            }

            SectionLabel("Multiplexers") {
                PreviewMarker()
                Spacer(Modifier.width(8.dp))
                TextAction("Rescan", { previewToast(context, "scan the host for tmux and herdr") })
            }
            CardGroup(footer = "motty looks for tmux and herdr sessions each time it connects; these switches are sample data.") {
                var tmux by remember { mutableStateOf(true) }
                var herdr by remember { mutableStateOf(false) }
                ListRow("tmux", subtitle = "Running", trailing = { AccentSwitch(tmux, { tmux = it }) })
                RowDivider()
                ListRow("herdr", subtitle = "Not running", trailing = { AccentSwitch(herdr, { herdr = it }) })
            }

            SectionLabel("motty-host") { PreviewMarker() }
            CardGroup {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(MottyColors.accentContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MottyColors.accent, modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Everything works", style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text)
                        MetaText("motty-host 0.1.0 · checked just now")
                    }
                    HeaderIconButton(Icons.Outlined.Refresh, "Check again", { previewToast(context, "check motty-host again") }, tint = MottyColors.textSecondary)
                }
                Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Install updates", style = MottyType.rowTitle, color = MottyColors.text, modifier = Modifier.weight(1f))
                    var selected by remember { mutableIntStateOf(1) }
                    SegmentPill(
                        listOf(Segment("Ask"), Segment("Auto"), Segment("Off")),
                        selected = selected,
                        onSelect = { selected = it },
                        container = MottyColors.background,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            CardGroup {
                ListRow("Agents", value = "2 hooked", preview = true, onClick = { onOpen(Route.SettingsPage(Page.HOST_AGENTS)) })
                RowDivider()
                ListRow("Options", preview = true, onClick = { onOpen(Route.SettingsPage(Page.HOST_OPTIONS)) })
                RowDivider()
                ListRow("Doctor", preview = true, onClick = { onOpen(Route.SettingsPage(Page.HOST_DOCTOR)) })
                RowDivider()
                ListRow("Pair this phone", preview = true, onClick = { onOpen(Route.SettingsPage(Page.HOST_PAIRING)) })
                RowDivider()
                ListRow("Push", subtitle = "Enable agent push for this host", onClick = onPush)
            }

            SectionLabel("Routes") { PreviewMarker() }
            CardGroup(footer = "motty will try local routes first, then your networks.") {
                ListRow("${host.hostname}:${host.port}", subtitle = "Direct", subtitleMono = true, trailing = { Badge("In use") })
                RowDivider()
                ListRow(
                    "Add route",
                    icon = Icons.Outlined.Add,
                    iconTint = MottyColors.accent,
                    titleColor = MottyColors.accent,
                    onClick = { previewToast(context, "add another address for this host") },
                    trailing = {},
                )
            }

            SectionLabel("Host key")
            CardGroup(footer = if (knownHost != null) "Trusted on first connection." else "No key pinned yet; motty asks on the first connection.") {
                if (knownHost != null) {
                    ListRow(knownHost.keyType, subtitle = knownHost.fingerprint, subtitleMono = true)
                    RowDivider()
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton("Copy", {
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("fingerprint", knownHost.fingerprint))
                            toast(context, "Fingerprint copied")
                        })
                        SmallButton("Forget", { onForgetHostKey(host) }, contentColor = MottyColors.destructive)
                    }
                } else {
                    ListRow("Not pinned", titleColor = MottyColors.textSecondary)
                }
            }

            Spacer(Modifier.height(20.dp))
            CardGroup {
                ListRow("Delete host", titleColor = MottyColors.destructive, onClick = { confirmDelete = true }, trailing = {})
            }
            Spacer(Modifier.height(32.dp))
        }
    }
    if (confirmDelete) DeleteHostDialog(host, onConfirm = { confirmDelete = false; actions.delete(host) }, onDismiss = { confirmDelete = false })
}
