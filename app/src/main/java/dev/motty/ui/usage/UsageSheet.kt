package dev.motty.ui.usage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.motty.features.Features
import dev.motty.features.usage.CostDay
import dev.motty.features.usage.ServerStats
import dev.motty.features.usage.UsageAccount
import dev.motty.features.usage.UsageWindow
import dev.motty.ui.agents.AgentAvatar
import dev.motty.ui.design.ChartColors
import dev.motty.ui.design.ContentCard
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PillChip
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.ProgressBar
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SecondaryButton
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.Text
import dev.motty.ui.design.previewToast
import java.util.Locale

/** Usage, cost and server load: the sheet behind the usage ring. */
@Composable
fun UsageSheetContent() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        SegmentPill(
            listOf(Segment("Usage"), Segment("Cost"), Segment("Servers")),
            selected = tab,
            onSelect = { tab = it },
            container = MottyColors.background,
        )
        PreviewMarker(Modifier.padding(start = 10.dp))
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        when (tab) {
            0 -> Features.usage.accounts.forEach { AccountCard(it) }
            1 -> CostTab()
            else -> ServersTab()
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun AccountCard(account: UsageAccount) {
    val context = LocalContext.current
    ContentCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AgentAvatar(account.kind, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(account.plan, color = MottyColors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("${account.kind.label} · ${account.host}", style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
            }
            MetaText(account.updated)
        }
        RowDivider(Modifier.padding(vertical = 12.dp), inset = 0.dp)
        for (window in account.windows) WindowRow(window)
        val first = account.windows.first()
        val pace = first.pace
        Text(
            when {
                first.percent >= 95 -> "${first.label} limit almost reached · resets in ${first.resetsIn}"
                pace != null && first.percent > pace -> "${first.label}: ahead of pace, may run out before ${first.resetsIn}"
                else -> "On pace"
            },
            style = MottyType.rowTitle,
            color = MottyColors.text,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (first.percent >= 60) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = MottyColors.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                SecondaryButton("Alert me when ${first.label} is free", { previewToast(context, "notify you when ${first.label} is free again") })
            }
        }
    }
}

@Composable
private fun WindowRow(window: UsageWindow) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(window.label, style = MottyType.meta, color = MottyColors.text, modifier = Modifier.weight(1f))
            Text("${window.percent}%", style = MottyType.meta, color = MottyColors.text)
            Spacer(Modifier.width(10.dp))
            MetaText(window.resetsIn)
        }
        ProgressBar(
            window.percent / 100f,
            Modifier.padding(top = 6.dp),
            color = if (window.percent >= 90) MottyColors.attention else MottyColors.accent,
            marker = window.pace?.let { it / 100f },
        )
    }
}

@Composable
private fun CostTab() {
    var days by remember { mutableIntStateOf(7) }
    var tokens by remember { mutableStateOf(false) }
    val data = Features.usage.cost(days)
    val models = data.flatMap { it.dollarsByModel.keys }.distinct()
    val colors = ChartColors.series
    val unit: (Double) -> String = { if (tokens) "${(it * 70).toInt()}k tok" else String.format(Locale.US, "$%.2f", it) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SegmentPill(listOf(Segment("7d"), Segment("30d")), selected = if (days == 7) 0 else 1, onSelect = { days = if (it == 0) 7 else 30 }, container = MottyColors.background)
        Spacer(Modifier.weight(1f))
        SegmentPill(listOf(Segment("$"), Segment("Tokens")), selected = if (tokens) 1 else 0, onSelect = { tokens = it == 1 }, container = MottyColors.background)
    }
    ContentCard {
        Text(unit(data.sumOf { it.dollarsByModel.values.sum() }), color = MottyColors.text, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        Text("last $days days", style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
        StackedBars(data, models)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            models.forEachIndexed { index, model ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(MottyShapes.small).background(colors[index % colors.size]))
                    Spacer(Modifier.width(8.dp))
                    Text(model, style = MottyType.meta, color = MottyColors.text, modifier = Modifier.weight(1f))
                    Text(unit(data.sumOf { it.dollarsByModel[model] ?: 0.0 }), style = MottyType.meta, color = MottyColors.text)
                }
            }
        }
        Text("Some models are unpriced.", style = MottyType.rowSubtitle, color = MottyColors.textSecondary, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun StackedBars(data: List<CostDay>, models: List<String>) {
    val colors = ChartColors.series
    val max = data.maxOf { it.dollarsByModel.values.sum() }.coerceAtLeast(0.01)
    Row(
        Modifier.fillMaxWidth().height(140.dp).padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (data.size > 10) 3.dp else 10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (day in data) {
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(MottyShapes.pill).background(ChartColors.track),
                verticalArrangement = Arrangement.Bottom,
            ) {
                models.forEachIndexed { index, model ->
                    val value = day.dollarsByModel[model] ?: 0.0
                    val height = (126 * value / max).toFloat().coerceAtLeast(0f)
                    if (value > 0) Box(Modifier.fillMaxWidth().height(height.dp).background(colors[index % colors.size]))
                }
            }
        }
    }
}

@Composable
private fun ServersTab() {
    val servers = Features.usage.servers
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val server = servers.getOrNull(selected) ?: return
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        servers.forEachIndexed { index, stats ->
            PillChip(stats.host, selected = index == selected, onClick = { selected = index }, outlined = true)
        }
    }
    ServerOverview(server)
}

@Composable
private fun ServerOverview(server: ServerStats) {
    val memoryPercent = (100 * server.memoryUsedGb / server.memoryTotalGb).toInt()
    val cpu = server.cpuPerCore.average().toInt()
    ContentCard {
        Text(server.host, color = MottyColors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("${server.kernel} · up ${server.uptime}", style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
        RowDivider(Modifier.padding(vertical = 12.dp), inset = 0.dp)
        Meter("CPU", cpu, "${server.cpuPerCore.size} cores")
        Meter("Memory", memoryPercent, String.format(Locale.US, "%.1f GB", server.memoryUsedGb))
        Row(Modifier.padding(top = 8.dp)) {
            MetaText("Load ${server.load}", Modifier.weight(1f))
            MetaText(String.format(Locale.US, "Swap %.1f GB", server.swapUsedGb))
        }
    }
    ContentCard {
        Text("CPU per core", color = MottyColors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().height(64.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            for (load in server.cpuPerCore) {
                Box(
                    Modifier
                        .weight(1f)
                        .height((56 * load / 100).coerceAtLeast(2).dp)
                        .clip(MottyShapes.small)
                        .background(if (load > 60) MottyColors.attention else MottyColors.accent),
                )
            }
        }
    }
    ContentCard {
        Text("Disks", color = MottyColors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        for ((mount, percent) in server.disks) Meter(mount, percent, null)
    }
    ContentCard {
        Text("Top programs", color = MottyColors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        for ((name, usage) in server.topPrograms) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(name, style = MottyType.rowSubtitle, color = MottyColors.text, modifier = Modifier.weight(1f))
                MetaText("$usage% CPU")
            }
        }
    }
}

/** A label, a bar, the percentage and an optional detail on one line, as in the server overview. */
@Composable
private fun Meter(label: String, percent: Int, detail: String?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MottyType.meta, color = MottyColors.text, modifier = Modifier.width(76.dp))
        ProgressBar(
            percent / 100f,
            Modifier.weight(1f),
            color = if (percent >= 85) MottyColors.destructive else MottyColors.ok,
        )
        Text("$percent%", style = MottyType.meta, color = MottyColors.text, modifier = Modifier.width(52.dp).padding(start = 10.dp))
        if (detail != null) MetaText(detail, Modifier.width(72.dp))
    }
}
