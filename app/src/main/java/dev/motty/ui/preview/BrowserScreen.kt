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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.motty.features.Features
import dev.motty.nav.Route
import dev.motty.ui.design.FloatingBar
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.SamplePageColors
import dev.motty.ui.design.Text
import dev.motty.ui.design.ToggleIconButton
import dev.motty.ui.design.previewToast

/**
 * The in-app browser for a dev server: the page fills the screen, a floating bar below holds
 * Back, the address with Refresh, Comment and Close. In comment mode a tap on an element pins a
 * numbered note for the agent.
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
    Column(Modifier.fillMaxSize().background(MottyColors.background).safeDrawingPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth().background(SamplePageColors.paper)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        server?.title ?: "Page",
                        color = SamplePageColors.ink,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).clickable { element("h1") },
                    )
                    PreviewMarker()
                }
                for (row in listOf("Invoice 2026-114 · 1 240,00 €", "Invoice 2026-115 · 380,50 €", "Invoice 2026-116 · 92,00 €")) {
                    Text(
                        row,
                        color = SamplePageColors.ink,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MottyShapes.small)
                            .background(SamplePageColors.card)
                            .clickable { element(row) }
                            .padding(16.dp),
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(MottyShapes.small)
                        .background(SamplePageColors.button)
                        .clickable { element("button.export") },
                    contentAlignment = Alignment.Center,
                ) { Text("Export PDF", color = SamplePageColors.onButton) }
                if (pins.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pins.forEachIndexed { index, _ ->
                            Box(Modifier.size(24.dp).background(MottyColors.accent, CircleShape), contentAlignment = Alignment.Center) {
                                Text("${index + 1}", color = MottyColors.onAccent, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
        FloatingBar {
            HeaderIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", { previewToast(context, "go back in the page history") })
            Row(
                Modifier.weight(1f).clip(MottyShapes.pill).background(MottyColors.high).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "localhost:${server?.port ?: 3000}/",
                    style = MottyType.rowSubtitle,
                    color = MottyColors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                HeaderIconButton(Icons.Outlined.Refresh, "Refresh", { previewToast(context, "reload the page") })
            }
            ToggleIconButton(Icons.AutoMirrored.Outlined.Comment, "Comment on page", checked = commenting, onCheckedChange = { commenting = it })
            HeaderIconButton(Icons.Filled.Close, "Close", onClose)
        }
    }
}
