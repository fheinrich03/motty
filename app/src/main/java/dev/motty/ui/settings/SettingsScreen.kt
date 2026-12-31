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
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import dev.motty.data.AppSettings
import dev.motty.nav.Status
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
 * general, help. Pages and switches without effect yet carry the "Not active yet" label.
 */
@Composable
fun SettingsScreen(
    hostCount: Int,
    keyCount: Int,
    onOpen: (Route) -> Unit,
    onAbout: () -> Unit,
    onBack: () -> Unit,
    startValue: String = "",
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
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
                PageLink(Page.NETWORKS, Icons.Outlined.Hub, onOpen)
            }

            SectionLabel("Terminal")
            CardGroup {
                PageLink(Page.THEME, Icons.Outlined.Palette, onOpen)
                RowDivider()
                PageLink(Page.FONTS, Icons.Outlined.TextFields, onOpen, value = "Size ${AppSettings.terminalTextSize.label}")
                RowDivider()
                PageLink(Page.ADVANCED, Icons.Outlined.Tune, onOpen)
            }

            SectionLabel("Agents")
            CardGroup {
                PageLink(Page.SETUP_GUIDE, Icons.Outlined.Build, onOpen)
                RowDivider()
                PageLink(Page.NOTIFICATIONS, Icons.Outlined.Notifications, onOpen, subtitle = "Agent push per host")
                RowDivider()
                PageLink(Page.CHAT_VIEW, Icons.AutoMirrored.Outlined.Chat, onOpen, subtitle = if (AppSettings.showAsChat.value) "Claude Code opens as chat" else "Claude Code opens in the terminal")
                RowDivider()
                PageLink(Page.SIDEBAR, Icons.AutoMirrored.Outlined.ViewSidebar, onOpen)
            }

            SectionLabel("Input")
            CardGroup {
                ListRow("Toolbar", icon = Icons.Outlined.KeyboardAlt, subtitle = "Keys, D-pad, volume keys", onClick = { onOpen(Route.Toolbar) })
                RowDivider()
                ListRow("Shortcuts", icon = Icons.Outlined.Layers, subtitle = "The ✳ panel above the keys", onClick = { onOpen(Route.Toolbar) })
                RowDivider()
                PageLink(Page.GESTURES, Icons.Outlined.Gesture, onOpen)
                RowDivider()
                PageLink(Page.RUNES, Icons.Outlined.Draw, onOpen)
                RowDivider()
                PageLink(Page.VOICE, Icons.Outlined.Mic, onOpen)
                RowDivider()
                PageLink(Page.HARDWARE_KEYBOARD, Icons.Outlined.Keyboard, onOpen)
            }

            SectionLabel("Security & sync")
            CardGroup(footer = "motty keeps SSH keys encrypted with the Android Keystore.") {
                InactiveSwitch("Biometrics for keys", Icons.Outlined.Fingerprint)
                RowDivider()
                InactiveSwitch("Biometrics on resume", Icons.Outlined.Shield)
                RowDivider()
                InactiveSwitch("File sync", Icons.Outlined.Sync)
                RowDivider()
                InactiveSwitch("Sync credentials", Icons.Outlined.Key)
                RowDivider()
                ListRow("Sync folder", icon = Icons.Outlined.Folder, inactive = true, onClick = { previewToast(context, "pick a sync folder") })
            }

            SectionLabel("General")
            CardGroup {
                ListRow("Start", icon = Icons.Outlined.Home, value = startValue.ifEmpty { null }, onClick = { onOpen(Route.HomeSettings) })
                RowDivider()
                ListRow(
                    "Updates",
                    icon = Icons.Outlined.SystemUpdate,
                    subtitle = if (AppSettings.snapshotUpdates.value) "Stable releases and snapshots" else "Stable releases from GitHub",
                    onClick = { onOpen(Route.Updates) },
                )
            }

            SectionLabel("Help")
            CardGroup {
                ListRow("Documentation", icon = Icons.AutoMirrored.Outlined.MenuBook, subtitle = "README on GitHub", onClick = { uriHandler.openUri(DOCS_URL) })
                RowDivider()
                PageLink(Page.SUPPORT, Icons.Outlined.Mail, onOpen)
                RowDivider()
                PageLink(Page.WHATS_NEW, Icons.Outlined.AutoAwesome, onOpen)
                RowDivider()
                ListRow("Preview features", icon = Icons.Outlined.Science, subtitle = "Sample data and what is not active yet", onClick = { page(Page.PREVIEW_FEATURES) })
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

/** A row that opens a settings page, labelled when the page has entries without effect. */
@Composable
private fun PageLink(page: Page, icon: ImageVector, onOpen: (Route) -> Unit, value: String? = null, subtitle: String? = null) = ListRow(
    page.title,
    icon = icon,
    value = value,
    subtitle = subtitle,
    inactive = page.status == Status.PREVIEW,
    partlyActive = page.status == Status.PARTLY,
    onClick = { onOpen(Route.SettingsPage(page)) },
)

/** A switch for a feature that does not exist yet: off, disabled and labelled. */
@Composable
private fun InactiveSwitch(label: String, icon: ImageVector) {
    ListRow(label, icon = icon, inactive = true, trailing = { AccentSwitch(false, null) })
}

private const val DOCS_URL = "https://github.com/fheinrich03/motty#readme"

