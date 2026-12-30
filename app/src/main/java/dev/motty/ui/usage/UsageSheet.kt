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
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.usage.CostDay
import dev.motty.features.usage.ServerStats
import dev.motty.features.usage.UsageAccount
import dev.motty.features.usage.UsageWindow
import dev.motty.ui.agents.AgentAvatar
import dev.motty.ui.common.SheetTitle
import dev.motty.ui.common.previewToast
import dev.motty.ui.theme.StatusColors
import java.util.Locale

/** Usage, cost and server load: the sheet behind the usage pill. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageSheetContent() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Usage", "Cost", "Servers")
    SheetTitle(tabs[tab], preview = true)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        tabs.forEachIndexed { index, label ->
            SegmentedButton(
                selected = tab == index,
                onClick = { tab = index },
                shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
            ) { Text(label) }
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 12.dp)) {
        when (tab) {
            0 -> Features.usage.accounts.forEach { AccountCard(it) }
            1 -> CostTab()
            else -> ServersTab()
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
private fun AccountCard(account: UsageAccount) {
    val context = LocalContext.current
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AgentAvatar(account.kind, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(account.plan, style = MaterialTheme.typography.titleMedium)
                Text("${account.kind.label} · ${account.host}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(account.updated, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(12.dp))
        for (window in account.windows) WindowRow(window)
        val first = account.windows.first()
        val pace = first.pace
        Text(
            when {
                first.percent >= 95 -> "${first.label} limit almost reached · resets in ${first.resetsIn}"
                pace != null && first.percent > pace -> "${first.label}: ahead of pace, may run out before ${first.resetsIn}"
                else -> "${first.label}: on pace"
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (first.percent >= 60) {
            OutlinedButton(onClick = { previewToast(context, "notify you when ${first.label} is free again") }, modifier = Modifier.padding(top = 8.dp)) {
                Icon(Icons.Filled.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Alert me when ${first.label} is free")
            }
        }
    }
}

@Composable
private fun WindowRow(window: UsageWindow) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(window.label, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(44.dp))
        Box(Modifier.weight(1f).height(8.dp)) {
            LinearProgressIndicator(
                progress = { window.percent / 100f },
                color = if (window.percent >= 90) StatusColors.attention else MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(),
            )
            window.pace?.let { pace ->
                Row(Modifier.fillMaxWidth().fillMaxHeight()) {
                    if (pace > 0) Spacer(Modifier.weight(pace.toFloat()))
                    Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.onSurface))
                    if (pace < 100) Spacer(Modifier.weight((100 - pace).toFloat()))
                }
            }
        }
        Text("${window.percent}%", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(48.dp).padding(start = 8.dp))
        Text(window.resetsIn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(56.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CostTab() {
    var days by remember { mutableIntStateOf(7) }
    var tokens by remember { mutableStateOf(false) }
    val data = Features.usage.cost(days)
    val models = data.flatMap { it.dollarsByModel.keys }.distinct()
    val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.secondary)
    val unit: (Double) -> String = { if (tokens) "${(it * 70).toInt()}k tok" else String.format(Locale.US, "$%.2f", it) }
    Card {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = days == 7, onClick = { days = 7 }, label = { Text("7d") })
            FilterChip(selected = days == 30, onClick = { days = 30 }, label = { Text("30d") })
            Spacer(Modifier.weight(1f))
            FilterChip(selected = !tokens, onClick = { tokens = false }, label = { Text("$") })
            FilterChip(selected = tokens, onClick = { tokens = true }, label = { Text("Tokens") })
        }
        Text(unit(data.sumOf { it.dollarsByModel.values.sum() }), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp))
        Text("last $days days", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StackedBars(data, models, colors)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
            models.forEachIndexed { index, model ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(10.dp).background(colors[index % colors.size], MaterialTheme.shapes.extraSmall))
                    Text(model, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Text("Some models are unpriced.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun StackedBars(data: List<CostDay>, models: List<String>, colors: List<Color>) {
    val max = data.maxOf { it.dollarsByModel.values.sum() }.coerceAtLeast(0.01)
    Row(
        Modifier.fillMaxWidth().height(140.dp).padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(if (data.size > 10) 2.dp else 6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (day in data) {
            val total = day.dollarsByModel.values.sum()
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
                models.forEachIndexed { index, model ->
                    val value = day.dollarsByModel[model] ?: 0.0
                    val height = (120 * value / max).toFloat().coerceAtLeast(0f)
                    if (value > 0) Box(Modifier.fillMaxWidth().height(height.dp).background(colors[index % colors.size]))
                }
                if (total == 0.0) Spacer(Modifier.height(1.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServersTab() {
    val servers = Features.usage.servers
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val server = servers.getOrNull(selected) ?: return
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        servers.forEachIndexed { index, s ->
            FilterChip(selected = index == selected, onClick = { selected = index }, label = { Text(s.host) })
        }
    }
    ServerOverview(server)
}

@Composable
private fun ServerOverview(server: ServerStats) {
    Card {
        Text("Overview", style = MaterialTheme.typography.titleSmall)
        Stat("Kernel", server.kernel)
        Stat("Uptime", server.uptime)
        Stat("Load", server.load)
        Stat("Memory", String.format(Locale.US, "%.1f / %.0f GB", server.memoryUsedGb, server.memoryTotalGb))
        Stat("Swap", String.format(Locale.US, "%.1f GB", server.swapUsedGb))
    }
    Card {
        Text("CPU per core", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().height(64.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            for (load in server.cpuPerCore) {
                Box(
                    Modifier
                        .weight(1f)
                        .height((56 * load / 100).coerceAtLeast(2).dp)
                        .background(if (load > 60) StatusColors.attention else MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall),
                )
            }
        }
    }
    Card {
        Text("Disks", style = MaterialTheme.typography.titleSmall)
        for ((mount, percent) in server.disks) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(mount, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(64.dp))
                LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.weight(1f))
                Text("$percent%", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
    Card {
        Text("Top programs", style = MaterialTheme.typography.titleSmall)
        for ((name, cpu) in server.topPrograms) Stat(name, "$cpu% CPU")
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
