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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.agents.chief
import dev.motty.features.chat.ChiefItem
import dev.motty.ui.design.BlockSurface
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PillSurface
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.ProgressRing
import dev.motty.ui.design.StatusDot
import dev.motty.ui.design.Text
import dev.motty.ui.design.previewToast

/** The Chief: one conversation about all agents, with their open work and what waits on you. */
@Composable
fun ChiefScreen(actions: ChatActions) {
    val agents = Features.agents
    val chief = agents.chief
    val waiting = agents.agents.firstOrNull { it.state == AgentState.NEEDS_YOU && it.ask is Ask.Approval && !it.archived }
    Column(Modifier.fillMaxSize().background(MottyColors.background).safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PillSurface {
                HeaderIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", actions.back)
                val contextPercent = chief?.context ?: 0
                ProgressRing(contextPercent / 100f, Modifier.padding(end = 12.dp), label = "$contextPercent")
            }
            Spacer(Modifier.width(8.dp))
            PreviewMarker()
            Spacer(Modifier.weight(1f))
            PillSurface {
                for (state in listOf(AgentState.NEEDS_YOU, AgentState.WORKING, AgentState.IDLE)) {
                    Row(
                        Modifier.padding(start = if (state == AgentState.NEEDS_YOU) 14.dp else 10.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AgentStateIndicator(state)
                        Text(agents.agents.count { it.state == state && !it.archived }.toString(), style = MottyType.meta, color = MottyColors.text)
                    }
                }
                Spacer(Modifier.width(14.dp))
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(Features.chat.chief) { _, item -> ChiefItemView(item) }
        }
        if (waiting != null) {
            val ask = waiting.ask as Ask.Approval
            BlockSurface(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MottyColors.raised) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusDot(MottyColors.attention)
                        Text("Waiting on you", style = MottyType.rowSubtitle, color = MottyColors.attention)
                    }
                    Text(waiting.title, style = MottyType.rowTitle, color = MottyColors.text, modifier = Modifier.padding(top = 4.dp))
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
            Text(
                item.text,
                style = MottyType.rowTitle,
                color = MottyColors.text,
                modifier = Modifier.widthIn(max = 320.dp).clip(MottyShapes.card).background(MottyColors.high).padding(14.dp),
            )
        }
        is ChiefItem.Fold -> {
            var open by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(Modifier.clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                    Text(item.summary, style = MottyType.rowSubtitle, color = MottyColors.textSecondary, modifier = Modifier.weight(1f))
                    Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null, tint = MottyColors.textSecondary)
                }
                if (open) {
                    for (update in item.updates) {
                        Row(Modifier.padding(start = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = MottyColors.ok)
                            Spacer(Modifier.width(6.dp))
                            Text(update, style = MottyType.rowSubtitle, color = MottyColors.text)
                        }
                    }
                }
                Text(item.text, style = MottyType.rowTitle, color = MottyColors.text, modifier = Modifier.padding(top = 6.dp))
                Row {
                    HeaderIconButton(Icons.AutoMirrored.Outlined.VolumeUp, "Read aloud", { previewToast(context, "read aloud") }, tint = MottyColors.textSecondary)
                    HeaderIconButton(Icons.Outlined.ContentCopy, "Copy", { previewToast(context, "copy the reply") }, tint = MottyColors.textSecondary)
                    HeaderIconButton(Icons.Outlined.Share, "Share", { previewToast(context, "share the reply") }, tint = MottyColors.textSecondary)
                }
            }
        }
        is ChiefItem.Event -> MetaText(item.text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    }
}
