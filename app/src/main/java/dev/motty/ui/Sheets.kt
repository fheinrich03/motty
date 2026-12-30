package dev.motty.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.motty.MottyViewModel
import dev.motty.features.Features
import dev.motty.features.agents.chief
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.ui.agents.AgentAvatar
import dev.motty.ui.common.GroupDivider
import dev.motty.ui.common.SettingsGroup
import dev.motty.ui.common.SettingsRow
import dev.motty.ui.common.SheetTitle
import dev.motty.ui.common.previewToast
import dev.motty.ui.common.toast
import dev.motty.ui.preview.WebServersSheetContent
import dev.motty.ui.settings.address
import dev.motty.ui.settings.transport
import dev.motty.ui.usage.UsageSheetContent

/** Shows the bottom sheet the navigator asks for, if any. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetHost(model: MottyViewModel) {
    val sheet = model.nav.sheet ?: return
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = sheet is Sheet.Usage)
    ModalBottomSheet(onDismissRequest = { model.nav.sheet = null }, sheetState = state, modifier = Modifier.testTag("sheet")) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            when (sheet) {
                Sheet.NewHost -> NewHostSheet(model)
                Sheet.Connect -> ConnectSheet(model)
                is Sheet.AgentMenu -> AgentMenuSheet(model, sheet.agentId)
                Sheet.ChiefSetup -> ChiefSetupSheet(model)
                Sheet.Usage -> UsageSheetContent()
                Sheet.WebServers -> WebServersSheetContent(onOpen = { model.nav.push(Route.Browser(it)) })
            }
        }
    }
}

@Composable
private fun NewHostSheet(model: MottyViewModel) {
    val context = LocalContext.current
    SheetTitle("Add host")
    SettingsGroup {
        SettingsRow(
            "Pair with QR",
            icon = Icons.Filled.QrCodeScanner,
            subtitle = "Scan the code motty-host shows; motty creates the key on this phone",
            preview = true,
            onClick = { previewToast(context, "scan the setup QR from motty-host") },
        )
        GroupDivider()
        SettingsRow(
            "Bring your own SSH",
            icon = Icons.Filled.Keyboard,
            subtitle = "Host, user, password or key, Mosh",
            onClick = { model.nav.push(Route.EditHost(null)) },
        )
    }
}

/** Agent-focused Home: pick a host to open a terminal on. */
@Composable
private fun ConnectSheet(model: MottyViewModel) {
    SheetTitle("Open a terminal")
    if (model.hosts.isEmpty()) {
        Text("No hosts yet.", modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    }
    SettingsGroup {
        model.hosts.forEachIndexed { index, host ->
            if (index > 0) GroupDivider()
            SettingsRow(host.label, subtitle = "${host.transport()} · ${host.address()}", onClick = { model.connect(host) })
        }
        if (model.hosts.isNotEmpty()) GroupDivider()
        SettingsRow("Add host", icon = Icons.Filled.Add, onClick = { model.nav.sheet = Sheet.NewHost })
    }
}

/** Long-press menu of an agent. */
@Composable
private fun AgentMenuSheet(model: MottyViewModel, agentId: String) {
    val context = LocalContext.current
    val agents = Features.agents
    val agent = agents.agent(agentId) ?: return
    fun done(text: String? = null) {
        model.nav.sheet = null
        text?.let { toast(context, it) }
    }
    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AgentAvatar(agent.kind, size = 36.dp)
        Column {
            Text(agent.title, style = MaterialTheme.typography.titleMedium)
            Text("${agent.host} · ${agent.project} · ${agent.model}", style = MaterialTheme.typography.bodySmall)
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SettingsGroup {
            SettingsRow("Reply", icon = Icons.AutoMirrored.Filled.Reply, onClick = { model.nav.push(Route.AgentDetail(agent.id)) })
            GroupDivider()
            if (agent.muted) {
                SettingsRow("Unmute notifications", icon = Icons.Filled.Notifications, onClick = { agents.setMuted(agent.id, false); done() })
            } else {
                SettingsRow("Mute notifications", icon = Icons.Filled.NotificationsOff, subtitle = "Approvals still notify", onClick = { agents.setMuted(agent.id, true); done() })
            }
            GroupDivider()
            if (agent.chief) {
                SettingsRow("Remove Chief", icon = Icons.Filled.EmojiEvents, onClick = { agents.setChief(agent.id, false); done() })
            } else {
                SettingsRow("Make Chief", icon = Icons.Filled.EmojiEvents, onClick = { agents.setChief(agent.id, true); done("${agent.title} is Chief") })
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup {
            SettingsRow("New pane", icon = Icons.Filled.Add, onClick = { done("Preview: open a new pane next to this agent") })
            GroupDivider()
            SettingsRow("Rename…", icon = Icons.Filled.Edit, onClick = { agents.rename(agent.id, agent.title + " (renamed)"); done() })
            GroupDivider()
            SettingsRow("Hand off…", icon = Icons.Filled.Handshake, onClick = { done("Preview: hand the task to another agent") })
            GroupDivider()
            SettingsRow("Move to…", icon = Icons.AutoMirrored.Filled.DriveFileMove, onClick = { done("Preview: move to another workspace") })
            GroupDivider()
            if (agent.archived) {
                SettingsRow("Unarchive", icon = Icons.Filled.Unarchive, onClick = { agents.setArchived(agent.id, false); done() })
            } else {
                SettingsRow("Archive", icon = Icons.Filled.Archive, onClick = { agents.setArchived(agent.id, true); done() })
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup {
            SettingsRow("Copy session id", icon = Icons.Filled.Tag, onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("session id", "sample-${agent.id}"))
                done("Copied (sample id)")
            })
            GroupDivider()
            SettingsRow("Copy tmux id", icon = Icons.Filled.Tag, onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("tmux id", "${agent.project}:1.0"))
                done("Copied (sample id)")
            })
        }
        Spacer(Modifier.height(12.dp))
        SettingsGroup {
            SettingsRow(
                "Close agent",
                icon = Icons.Filled.Close,
                titleColor = MaterialTheme.colorScheme.error,
                onClick = { agents.close(agent.id); done() },
                trailing = {},
            )
        }
    }
}

/** Start a Chief: one agent that watches all others. */
@Composable
private fun ChiefSetupSheet(model: MottyViewModel) {
    val agents = Features.agents
    var host by remember { mutableIntStateOf(0) }
    val hosts = agents.workspaces.map { it.host }.distinct()
    SheetTitle("Chief", preview = true)
    Text(
        "A Chief is an agent you talk to about all the others. Pick where it runs; motty starts it in a new tmux window.",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
    SettingsGroup {
        hosts.forEachIndexed { index, name ->
            if (index > 0) GroupDivider()
            SettingsRow(name, subtitle = if (index == host) "Selected" else null, onClick = { host = index })
        }
        HorizontalDivider()
        SettingsRow("Agent", value = "Claude Code")
        GroupDivider()
        SettingsRow("Run in", value = "~/chief")
    }
    Button(
        onClick = {
            val candidate = agents.agents.firstOrNull { it.host == hosts.getOrNull(host) } ?: agents.agents.firstOrNull()
            candidate?.let { agents.setChief(it.id, true) }
            model.nav.sheet = null
            if (agents.chief != null) model.nav.push(Route.Chief)
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
    ) { Text("Start Chief") }
}
