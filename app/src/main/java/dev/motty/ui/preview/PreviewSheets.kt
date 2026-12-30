package dev.motty.ui.preview

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Storage
import dev.motty.ui.design.Icon
import dev.motty.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.preview.WebServer
import dev.motty.ui.design.Badge
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.SheetHeader
import dev.motty.ui.design.previewToast

/** The tabs of the preview sheet, in the order the terminal's compass shows them. */
enum class PreviewTab(val label: String) { WEB("Web servers"), SIMULATORS("Simulators"), MAC_APPS("Mac apps") }

/** Home's globe: the dev servers on every host, grouped by host. */
@Composable
fun WebServersSheetContent(onOpen: (String) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SheetHeader("Web servers", preview = true)
        WebServerList(onOpen)
    }
}

/** Home's phone icon: simulators and Mac apps the hosts could stream. */
@Composable
fun DevicesSheetContent() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(PreviewTab.SIMULATORS, PreviewTab.MAC_APPS)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        TabRow(tabs, tab) { tab = it }
        DeviceList(tabs[tab])
    }
}

/** The terminal's compass: web servers, simulators and Mac apps in one sheet. */
@Composable
fun PreviewSheetContent(onOpen: (String) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = PreviewTab.entries
    Column(Modifier.verticalScroll(rememberScrollState())) {
        TabRow(tabs, tab) { tab = it }
        if (tabs[tab] == PreviewTab.WEB) WebServerList(onOpen) else DeviceList(tabs[tab])
    }
}

@Composable
private fun TabRow(tabs: List<PreviewTab>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        SegmentPill(tabs.map { Segment(it.label) }, selected, onSelect, container = MottyColors.background)
        Spacer(Modifier.width(10.dp))
        PreviewMarker()
    }
}

private fun previewHosts(): List<String> =
    (Features.agents.workspaces.map { it.host } + Features.webServers.servers.map { it.host }).distinct()

@Composable
private fun WebServerList(onOpen: (String) -> Unit) {
    val source = Features.webServers
    if (source.servers.isEmpty()) {
        Footnote("No dev servers running. Start one in a terminal and it shows up here.", Modifier.padding(20.dp))
        return
    }
    for ((host, servers) in source.servers.groupBy { it.host }) {
        SectionLabel(host)
        CardGroup {
            servers.forEachIndexed { index, server ->
                if (index > 0) RowDivider()
                ServerRow(server, onOpen = { onOpen(server.id) }, onStop = { source.stop(server.id) })
            }
        }
    }
    Spacer(Modifier.size(24.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServerRow(server: WebServer, onOpen: () -> Unit, onStop: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .testTag("server-${server.id}")
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Storage, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(server.title, style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text)
                    if (server.current) Badge("Current", Modifier.padding(start = 8.dp))
                }
                MetaText("PID ${server.pid} · ${server.process} · PORT ${server.port}")
            }
        }
        PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
            PopoverItem("Open", { menu = false; onOpen() }, Icons.Outlined.OpenInBrowser)
            PopoverGap()
            PopoverItem("Stop", { menu = false; onStop() }, Icons.Filled.Close, destructive = true)
        }
    }
}

@Composable
private fun DeviceList(tab: PreviewTab) {
    val context = LocalContext.current
    val (empty, all) = when (tab) {
        PreviewTab.MAC_APPS -> "No Mac apps shared" to "All apps"
        else -> "No simulators running" to "All simulators"
    }
    for (host in previewHosts()) {
        SectionLabel(host)
        CardGroup {
            ListRow(empty, titleColor = MottyColors.textSecondary)
            RowDivider()
            ListRow(all, icon = Icons.Outlined.Layers, onClick = { previewToast(context, "list ${all.lowercase()} on $host") })
        }
    }
    Spacer(Modifier.size(24.dp))
}
