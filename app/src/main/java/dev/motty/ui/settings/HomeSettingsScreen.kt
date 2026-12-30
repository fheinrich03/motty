package dev.motty.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.motty.data.HomeStyle
import dev.motty.nav.Route
import dev.motty.ui.common.GroupDivider
import dev.motty.ui.common.MottyScaffold
import dev.motty.ui.common.PreviewNote
import dev.motty.ui.common.SectionHeader
import dev.motty.ui.common.SettingsGroup
import dev.motty.ui.common.SettingsRow

/** Settings › Home: which Home to show, its options and the inbox behaviour. */
@Composable
fun HomeSettingsScreen(style: HomeStyle, onStyle: (HomeStyle) -> Unit, onBack: () -> Unit) {
    MottyScaffold(Route.HomeSettings, onBack = onBack, title = "Home & inbox") { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader("Style")
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StyleCard(
                    title = "Agent-focused",
                    text = "Every agent on every host, by what needs you.",
                    selected = style == HomeStyle.AGENT,
                    onClick = { onStyle(HomeStyle.AGENT) },
                    modifier = Modifier.weight(1f).testTag("style-agent"),
                ) { AgentMock() }
                StyleCard(
                    title = "Terminal-focused",
                    text = "Your sessions and hosts, one tap to a terminal.",
                    selected = style == HomeStyle.TERMINAL,
                    onClick = { onStyle(HomeStyle.TERMINAL) },
                    modifier = Modifier.weight(1f).testTag("style-terminal"),
                ) { TerminalMock() }
            }
            Text(
                "Add and edit hosts in Settings › Hosts, whichever Home you use.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            PreviewNote("The style works; the options below are samples.")
            Spacer(Modifier.height(8.dp))
            SettingsGroup(footer = "Screen stays on while Home is open.") {
                PreviewToggle("home.keepOn", "Keep screen on", Icons.Filled.LightMode)
            }
            SectionHeader("Terminal-focused Home")
            SettingsGroup {
                PreviewToggle("home.asList", "Sessions as list", Icons.AutoMirrored.Filled.List)
                GroupDivider()
                PreviewToggle("home.combine", "Combine sessions", Icons.Filled.Layers)
            }
            SectionHeader("Header icons")
            SettingsGroup {
                PreviewToggle("home.iconInbox", "Inbox", Icons.Filled.Inbox, default = true)
                GroupDivider()
                PreviewToggle("home.iconWeb", "Web servers", Icons.Filled.Language, default = true)
                GroupDivider()
                PreviewToggle("home.iconUsage", "Usage", Icons.Filled.QueryStats, default = true)
            }
            SectionHeader("Inbox")
            SettingsGroup(footer = "Approvals stay until answered, finished agents for 10 minutes; after 6 hours rows are archived.") {
                PreviewToggle("home.tapOpensSession", "Tap opens the session", Icons.Filled.TouchApp)
                GroupDivider()
                PreviewToggle("home.demo", "Show demo data", Icons.Filled.Visibility, default = true)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun PreviewToggle(key: String, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, default: Boolean = false) {
    val checked = PreviewSettings.values[key] as? Boolean ?: default
    SettingsRow(label, icon = icon, trailing = { Switch(checked, { PreviewSettings.values[key] = it }) })
}

@Composable
private fun StyleCard(
    title: String,
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    mock: @Composable () -> Unit,
) {
    Column(modifier) {
        Surface(
            onClick = onClick,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(2.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().height(150.dp),
        ) {
            Box(Modifier.padding(12.dp)) { mock() }
        }
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AgentMock() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (color in listOf(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small).padding(8.dp),
            ) {
                Box(Modifier.size(8.dp).background(color, CircleShape))
            }
        }
    }
}

@Composable
private fun TerminalMock() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(2) { Box(Modifier.weight(1f).height(56.dp).background(Color(0xFF1B1F24), MaterialTheme.shapes.small)) }
        }
        repeat(2) {
            Box(Modifier.fillMaxWidth().height(18.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small))
        }
    }
}
