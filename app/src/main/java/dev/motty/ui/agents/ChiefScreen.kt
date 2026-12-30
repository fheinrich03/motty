package dev.motty.ui.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.agents.chief
import dev.motty.features.chat.ChiefItem
import dev.motty.ui.common.PreviewTag
import dev.motty.ui.common.StatusDot
import dev.motty.ui.common.previewToast
import dev.motty.ui.theme.StatusColors

/** The Chief: one conversation about all agents, with their open work and what waits on you. */
@Composable
fun ChiefScreen(actions: ChatActions) {
    val agents = Features.agents
    val chief = agents.chief
    val waiting = agents.agents.firstOrNull { it.state == AgentState.NEEDS_YOU && it.ask is Ask.Approval && !it.archived }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
                    IconButton(onClick = actions.back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(progress = { (chief?.context ?: 0) / 100f }, modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                        Text("${chief?.context ?: 0}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            PreviewTag()
            Spacer(Modifier.weight(1f))
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (state in listOf(AgentState.NEEDS_YOU, AgentState.WORKING, AgentState.IDLE)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            AgentStateIndicator(state)
                            Text(agents.agents.count { it.state == state && !it.archived }.toString(), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(Features.chat.chief) { _, item -> ChiefItemView(item) }
        }
        if (waiting != null) {
            val ask = waiting.ask as Ask.Approval
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusDot(StatusColors.attention)
                        Text("Waiting on you", style = MaterialTheme.typography.labelLarge, color = StatusColors.attention)
                    }
                    Text(waiting.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                }
            }
            ApprovalBar(ask, onApprove = { agents.approve(waiting.id) }, onDeny = { agents.deny(waiting.id) })
        }
        Composer(placeholder = "Chat via motty…", onSend = { Features.chat.sendToChief(it) }, actions = actions)
    }
}

@Composable
private fun ChiefItemView(item: ChiefItem) {
    val context = LocalContext.current
    when (item) {
        is ChiefItem.Prompt -> Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), contentAlignment = Alignment.CenterEnd) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.widthIn(max = 320.dp)) {
                Text(item.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(14.dp))
            }
        }
        is ChiefItem.Fold -> {
            var open by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(Modifier.clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                    Text(item.summary, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
                }
                if (open) {
                    for (update in item.updates) {
                        Row(Modifier.padding(start = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = StatusColors.ok)
                            Spacer(Modifier.width(6.dp))
                            Text(update, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Text(item.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp))
                Row {
                    IconButton(onClick = { previewToast(context, "read aloud") }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Read aloud") }
                    IconButton(onClick = { previewToast(context, "copy the reply") }) { Icon(Icons.Filled.ContentCopy, contentDescription = "Copy") }
                    IconButton(onClick = { previewToast(context, "share the reply") }) { Icon(Icons.Filled.Share, contentDescription = "Share") }
                }
            }
        }
        is ChiefItem.Event -> Text(
            item.text,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}
