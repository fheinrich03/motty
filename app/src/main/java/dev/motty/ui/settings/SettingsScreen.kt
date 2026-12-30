package dev.motty.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardAlt
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Support
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.motty.nav.Route
import dev.motty.ui.common.GroupDivider
import dev.motty.ui.common.MottyScaffold
import dev.motty.ui.common.SectionHeader
import dev.motty.ui.common.SettingsGroup
import dev.motty.ui.common.SettingsRow

/** The settings root, grouped like Moshi's: connections, agents, terminal, appearance, app. */
@Composable
fun SettingsScreen(
    hostCount: Int,
    keyCount: Int,
    onOpen: (Route) -> Unit,
    onPush: () -> Unit,
    onAbout: () -> Unit,
    onBack: () -> Unit,
) {
    fun page(page: Page) = onOpen(Route.SettingsPage(page))
    MottyScaffold(Route.Settings, onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader("Connections")
            SettingsGroup {
                SettingsRow("Hosts", icon = Icons.Filled.Dns, value = hostCount.toString(), onClick = { onOpen(Route.Hosts) })
                GroupDivider()
                SettingsRow("SSH keys", icon = Icons.Filled.Key, value = keyCount.toString(), onClick = { onOpen(Route.Keys) })
                GroupDivider()
                SettingsRow("Networks", icon = Icons.Filled.Hub, preview = true, onClick = { page(Page.NETWORKS) })
            }

            SectionHeader("Agents")
            SettingsGroup {
                SettingsRow("Setup guide", icon = Icons.Filled.Build, subtitle = "Install motty-host", preview = true, onClick = { page(Page.SETUP_GUIDE) })
                GroupDivider()
                SettingsRow("Notifications", icon = Icons.Filled.Notifications, subtitle = "Agent push", onClick = { page(Page.NOTIFICATIONS) })
                GroupDivider()
                SettingsRow("Push setup", icon = Icons.Filled.Notifications, subtitle = "Enable push per host", onClick = onPush)
                GroupDivider()
                SettingsRow("Home & inbox", icon = Icons.Filled.Home, onClick = { onOpen(Route.HomeSettings) })
                GroupDivider()
                SettingsRow("Sidebar", icon = Icons.AutoMirrored.Filled.ViewSidebar, preview = true, onClick = { page(Page.SIDEBAR) })
                GroupDivider()
                SettingsRow("Chat View", icon = Icons.AutoMirrored.Filled.Chat, preview = true, onClick = { page(Page.CHAT_VIEW) })
                GroupDivider()
                SettingsRow("Chief", icon = Icons.Filled.EmojiEvents, preview = true, onClick = { page(Page.CHIEF) })
            }

            SectionHeader("Terminal")
            SettingsGroup {
                SettingsRow("Toolbar & shortcuts", icon = Icons.Filled.KeyboardAlt, subtitle = "Keys, D-pad, shortcut panel, volume keys", onClick = { onOpen(Route.Toolbar) })
                GroupDivider()
                SettingsRow("Gestures", icon = Icons.Filled.Gesture, preview = true, onClick = { page(Page.GESTURES) })
                GroupDivider()
                SettingsRow("Runes", icon = Icons.Filled.Draw, preview = true, onClick = { page(Page.RUNES) })
                GroupDivider()
                SettingsRow("Hardware keyboard", icon = Icons.Filled.Keyboard, preview = true, onClick = { page(Page.HARDWARE_KEYBOARD) })
                GroupDivider()
                SettingsRow("Voice", icon = Icons.Filled.Mic, preview = true, onClick = { page(Page.VOICE) })
                GroupDivider()
                SettingsRow("Advanced", icon = Icons.Filled.Tune, preview = true, onClick = { page(Page.ADVANCED) })
            }

            SectionHeader("Appearance")
            SettingsGroup {
                SettingsRow("Theme", icon = Icons.Filled.Palette, preview = true, onClick = { page(Page.THEME) })
                GroupDivider()
                SettingsRow("Fonts & size", icon = Icons.Filled.TextFields, preview = true, onClick = { page(Page.FONTS) })
            }

            SectionHeader("motty")
            SettingsGroup {
                SettingsRow("Security", icon = Icons.Filled.Security, preview = true, onClick = { page(Page.SECURITY) })
                GroupDivider()
                SettingsRow("Support", icon = Icons.Filled.Support, preview = true, onClick = { page(Page.SUPPORT) })
                GroupDivider()
                SettingsRow("About", icon = Icons.Filled.Info, subtitle = "Version, license, notices", onClick = onAbout)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
