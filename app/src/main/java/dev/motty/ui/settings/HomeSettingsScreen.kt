package dev.motty.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.motty.data.AppSettings
import dev.motty.data.BoolSetting
import dev.motty.nav.Route
import dev.motty.ui.design.AccentSwitch
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.home.TapOpens

/** Settings › Home: what a tap on an agent opens and what Home shows. Home's view is picked on Home itself. */
@Composable
fun HomeSettingsScreen(onBack: () -> Unit) {
    PageScaffold(Route.HomeSettings.title, onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            Footnote("Switch between Inbox, Spaces and Terminals in the bottom bar of Home.", Modifier.padding(16.dp).testTag("home-view-hint"))
            SectionLabel("Tapping an agent")
            CardGroup(footer = "Applies to the inbox and Spaces. A tap on a notification always opens its session.") {
                ChoiceRow(
                    "Opens",
                    TapOpens.entries.map { it.label },
                    selected = TapOpens.current.ordinal,
                    onSelect = { AppSettings.tapOpens.value = it },
                    icon = Icons.Outlined.TouchApp,
                )
            }
            SectionLabel("On Home")
            CardGroup {
                SettingToggle(AppSettings.chiefButton, "Chief button", Icons.Outlined.EmojiEvents, subtitle = "The chat button on Home (the Chief itself is sample data)")
                RowDivider()
                SettingToggle(AppSettings.headerDevices, "Devices icon", Icons.Outlined.PhoneAndroid)
                RowDivider()
                SettingToggle(AppSettings.headerWebServers, "Web servers icon", Icons.Outlined.Language)
                RowDivider()
                SettingToggle(AppSettings.keepScreenOn, "Keep screen on", Icons.Outlined.LightMode, subtitle = "Screen stays on while Home is open")
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SettingToggle(setting: BoolSetting, label: String, icon: ImageVector, subtitle: String? = null) {
    ListRow(
        label,
        icon = icon,
        subtitle = subtitle,
        onClick = { setting.value = !setting.value },
        trailing = { AccentSwitch(setting.value, { setting.value = it }) },
    )
}
