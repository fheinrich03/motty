package dev.motty.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardAlt
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.motty.nav.Route
import dev.motty.ui.design.AccentSwitch
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Text
import dev.motty.ui.design.previewToast

/**
 * The settings root in Moshi's order: connections, terminal, agents, input, security & sync,
 * general, help. Rows with sample content carry the grey preview dot.
 */
@Composable
fun SettingsScreen(
    hostCount: Int,
    keyCount: Int,
    onOpen: (Route) -> Unit,
    onPush: () -> Unit,
    onAbout: () -> Unit,
    onBack: () -> Unit,
    startValue: String = "",
) {
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    fun page(page: Page) = onOpen(Route.SettingsPage(page))
    PageScaffold(Route.Settings.title, onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionLabel("Connections")
            CardGroup {
                ListRow("Hosts", icon = Icons.Outlined.Dns, value = hostCount.toString(), onClick = { onOpen(Route.Hosts) })
                RowDivider()
                ListRow("SSH keys", icon = Icons.Outlined.Key, value = keyCount.toString(), onClick = { onOpen(Route.Keys) })
                RowDivider()
                ListRow("Networks", icon = Icons.Outlined.Hub, preview = true, onClick = { page(Page.NETWORKS) })
            }

            SectionLabel("Terminal")
            CardGroup {
                ListRow("Theme", icon = Icons.Outlined.Palette, value = "motty", preview = true, onClick = { page(Page.THEME) })
                RowDivider()
                ListRow("Fonts & size", icon = Icons.Outlined.TextFields, value = "Monospace", preview = true, onClick = { page(Page.FONTS) })
                RowDivider()
                ListRow("Advanced", icon = Icons.Outlined.Tune, preview = true, onClick = { page(Page.ADVANCED) })
            }

            SectionLabel("Agents")
            CardGroup {
                ListRow("Setup guide", icon = Icons.Outlined.Build, preview = true, onClick = { page(Page.SETUP_GUIDE) })
                RowDivider()
                ListRow("Notifications", icon = Icons.Outlined.Notifications, subtitle = "Agent push per host", onClick = { page(Page.NOTIFICATIONS) })
                RowDivider()
                ListRow("Chat View", icon = Icons.AutoMirrored.Outlined.Chat, preview = true, onClick = { page(Page.CHAT_VIEW) })
                RowDivider()
                ListRow("Sidebar", icon = Icons.AutoMirrored.Outlined.ViewSidebar, preview = true, onClick = { page(Page.SIDEBAR) })
            }

            SectionLabel("Input")
            CardGroup {
                ListRow("Toolbar", icon = Icons.Outlined.KeyboardAlt, subtitle = "Keys, D-pad, volume keys", onClick = { onOpen(Route.Toolbar) })
                RowDivider()
                ListRow("Shortcuts", icon = Icons.Outlined.Layers, subtitle = "The ✳ panel above the keys", onClick = { onOpen(Route.Toolbar) })
                RowDivider()
                ListRow("Gestures", icon = Icons.Outlined.Gesture, preview = true, onClick = { page(Page.GESTURES) })
                RowDivider()
                ListRow("Runes", icon = Icons.Outlined.Draw, preview = true, onClick = { page(Page.RUNES) })
                RowDivider()
                ListRow("Voice", icon = Icons.Outlined.Mic, preview = true, onClick = { page(Page.VOICE) })
                RowDivider()
                ListRow("External keyboard", icon = Icons.Outlined.Keyboard, preview = true, onClick = { page(Page.HARDWARE_KEYBOARD) })
            }

            SectionLabel("Security & sync")
            CardGroup(footer = "motty keeps keys encrypted with the Android Keystore today.") {
                PreviewSwitch("sec.bioKeys", "Biometrics for keys", Icons.Outlined.Fingerprint)
                RowDivider()
                PreviewSwitch("sec.bioResume", "Biometrics on resume", Icons.Outlined.Shield)
                RowDivider()
                PreviewSwitch("sync.files", "File sync", Icons.Outlined.Sync)
                RowDivider()
                PreviewSwitch("sync.credentials", "Sync credentials", Icons.Outlined.Key)
                RowDivider()
                ListRow("Sync folder", icon = Icons.Outlined.Folder, value = "Not set", preview = true, onClick = { previewToast(context, "pick a sync folder") })
            }

            SectionLabel("General")
            CardGroup {
                ListRow("Start", icon = Icons.Outlined.Home, value = startValue.ifEmpty { null }, onClick = { onOpen(Route.HomeSettings) })
            }

            SectionLabel("Help")
            CardGroup {
                ListRow("Documentation", icon = Icons.AutoMirrored.Outlined.MenuBook, preview = true, onClick = { previewToast(context, "open the documentation") })
                RowDivider()
                ListRow("Support", icon = Icons.Outlined.Mail, preview = true, onClick = { page(Page.SUPPORT) })
                RowDivider()
                ListRow("What's new", icon = Icons.Outlined.AutoAwesome, preview = true, onClick = { page(Page.WHATS_NEW) })
                RowDivider()
                ListRow("Preview features", icon = Icons.Outlined.Science, onClick = { page(Page.PREVIEW_FEATURES) })
                RowDivider()
                ListRow("Open-source licenses", icon = Icons.AutoMirrored.Outlined.HelpOutline, subtitle = "About motty", onClick = onAbout)
            }
            Text(
                "Version $version",
                style = MottyType.rowSubtitle,
                color = MottyColors.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PreviewSwitch(key: String, label: String, icon: ImageVector) {
    val checked = PreviewSettings.values[key] as? Boolean ?: false
    ListRow(
        label,
        icon = icon,
        preview = true,
        onClick = { PreviewSettings.values[key] = !checked },
        trailing = { AccentSwitch(checked, { PreviewSettings.values[key] = it }) },
    )
}
