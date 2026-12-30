package dev.motty.ui.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import dev.motty.nav.Route
import dev.motty.ui.common.PreviewTag
import dev.motty.ui.common.previewToast

/**
 * The in-app browser for a dev server: page above, bar below with Back, address, Refresh,
 * Comment and Close. In comment mode a tap on an element pins a numbered note for the agent.
 */
@Composable
fun BrowserScreen(route: Route.Browser, onClose: () -> Unit) {
    val context = LocalContext.current
    val server = Features.webServers.server(route.serverId)
    var commenting by rememberSaveable { mutableStateOf(false) }
    val pins = remember { mutableStateListOf<String>() }
    fun element(name: String) {
        if (commenting) {
            pins += name
            previewToast(context, "comment on \"$name\" goes into the composer as pin ${pins.size}")
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp).background(Color(0xFFF7F7F9), MaterialTheme.shapes.large)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(server?.title ?: "Page", color = Color(0xFF1B1B1F), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).clickable { element("h1") })
                    PreviewTag()
                }
                for (row in listOf("Invoice 2026-114 · 1 240,00 €", "Invoice 2026-115 · 380,50 €", "Invoice 2026-116 · 92,00 €")) {
                    Surface(color = Color.White, shape = MaterialTheme.shapes.medium, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth().clickable { element(row) }) {
                        Text(row, color = Color(0xFF1B1B1F), modifier = Modifier.padding(16.dp))
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(48.dp).background(Color(0xFF4F5BD5), MaterialTheme.shapes.extraLarge).clickable { element("button.export") },
                    contentAlignment = Alignment.Center,
                ) { Text("Export PDF", color = Color.White) }
                if (pins.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pins.forEachIndexed { index, _ ->
                            Box(Modifier.size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                                Text("${index + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.extraLarge, modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { previewToast(context, "go back in the page history") }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Text(
                    "localhost:${server?.port ?: 3000}/",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                IconButton(onClick = { previewToast(context, "reload the page") }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
                IconToggleButton(checked = commenting, onCheckedChange = { commenting = it }) {
                    Icon(Icons.AutoMirrored.Filled.Comment, contentDescription = "Comment on page")
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") }
            }
        }
    }
}
