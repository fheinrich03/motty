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
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyboardAlt
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.motty.data.AppSettings
import dev.motty.nav.Route
import dev.motty.nav.Status
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Text

/**
 * The settings root: four sections, and every row opens one page. Pages with entries that do
 * nothing yet carry the "Not active yet" label.
 */
@Composable
fun SettingsScreen(
    hostCount: Int,
    keyCount: Int,
    onOpen: (Route) -> Unit,
    onBack: () -> Unit,
    startValue: String = "",
) {
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    PageScaffold(Route.Settings.title, onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionLabel("Connections")
            CardGroup {
                ListRow("Hosts", icon = Icons.Outlined.Dns, value = hostCount.toString(), onClick = { onOpen(Route.Hosts) })
                RowDivider()
                ListRow("SSH keys", icon = Icons.Outlined.Key, value = keyCount.toString(), onClick = { onOpen(Route.Keys) })
                RowDivider()
                ListRow(
                    Route.Transfer.title,
                    icon = Icons.Outlined.ImportExport,
                    subtitle = "Move settings, hosts and keys to another device",
                    onClick = { onOpen(Route.Transfer) },
                )
            }

            SectionLabel("Agents")
            CardGroup {
                PageLink(Page.SETUP_PUSH, Icons.Outlined.Build, onOpen, subtitle = "Install motty-host, push per host")
                RowDivider()
                PageLink(
                    Page.CHAT_VIEW,
                    Icons.AutoMirrored.Outlined.Chat,
                    onOpen,
                    subtitle = if (AppSettings.showAsChat.value) "Claude Code opens as chat" else "Claude Code opens in the terminal",
                )
            }

            SectionLabel("App")
            CardGroup {
                ListRow(Route.HomeSettings.title, icon = Icons.Outlined.Home, value = startValue.ifEmpty { null }, onClick = { onOpen(Route.HomeSettings) })
                RowDivider()
                PageLink(Page.APPEARANCE, Icons.Outlined.Palette, onOpen, subtitle = "Theme, fonts and text size")
                RowDivider()
                PageLink(Page.TERMINAL, Icons.Outlined.Terminal, onOpen, subtitle = "Reconnect, scrolling, cursor, security")
                RowDivider()
                ListRow("Toolbar & shortcuts", icon = Icons.Outlined.KeyboardAlt, subtitle = "Keys, D-pad, volume keys, the ✳ panel", onClick = { onOpen(Route.Toolbar) })
                RowDivider()
                PageLink(Page.INPUT, Icons.Outlined.Gesture, onOpen)
                RowDivider()
                ListRow(
                    Route.Updates.title,
                    icon = Icons.Outlined.SystemUpdate,
                    subtitle = if (AppSettings.snapshotUpdates.value) "Stable releases and snapshots" else "Stable releases from GitHub",
                    onClick = { onOpen(Route.Updates) },
                )
            }

            SectionLabel("Help")
            CardGroup {
                PageLink(Page.HELP, Icons.AutoMirrored.Outlined.HelpOutline, onOpen, subtitle = "Documentation, bug reports, what's new, licenses")
                RowDivider()
                ListRow(
                    Page.PREVIEW_FEATURES.title,
                    icon = Icons.Outlined.Science,
                    subtitle = "Sample data and what is not active yet",
                    onClick = { onOpen(Route.SettingsPage(Page.PREVIEW_FEATURES)) },
                )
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
