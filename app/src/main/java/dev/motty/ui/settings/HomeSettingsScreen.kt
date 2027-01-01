package dev.motty.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.motty.data.AppSettings
import dev.motty.data.BoolSetting
import dev.motty.data.HomeStyle
import dev.motty.nav.Route
import dev.motty.ui.design.AccentSwitch
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.Icon
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Text
import dev.motty.ui.home.TapOpens

/** Settings › Home: which Home to show, what a tap on an agent opens and what Home shows. */
@Composable
fun HomeSettingsScreen(style: HomeStyle, onStyle: (HomeStyle) -> Unit, onBack: () -> Unit) {
    PageScaffold(Route.HomeSettings.title, onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionLabel("Style")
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
            Footnote("Add and edit hosts in Settings › Hosts, whichever Home you use.", Modifier.padding(16.dp))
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
                SettingToggle(AppSettings.headerInbox, "Inbox icon", Icons.Outlined.Inbox, subtitle = "Terminal-focused Home")
                RowDivider()
                SettingToggle(AppSettings.keepScreenOn, "Keep screen on", Icons.Outlined.LightMode, subtitle = "Screen stays on while Home is open")
                RowDivider()
                InactiveToggle("Sessions as list", Icons.AutoMirrored.Outlined.List, subtitle = "Terminal-focused Home")
                RowDivider()
                InactiveToggle("Combine sessions", Icons.Outlined.Layers, subtitle = "Terminal-focused Home")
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

/** A switch for a feature that does not exist yet: off, disabled and labelled. */
@Composable
private fun InactiveToggle(label: String, icon: ImageVector, subtitle: String? = null) {
    ListRow(label, icon = icon, subtitle = subtitle, inactive = true, trailing = { AccentSwitch(false, null) })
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
        Box(
            Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(MottyShapes.card)
                .background(MottyColors.background)
                .border(BorderStroke(2.dp, if (selected) MottyColors.accent else MottyColors.raised), MottyShapes.card)
                .clickable(onClick = onClick)
                .padding(12.dp),
        ) { mock() }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MottyType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = MottyColors.text, modifier = Modifier.weight(1f))
            if (selected) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = MottyColors.accent, modifier = Modifier.size(20.dp))
        }
        Text(text, style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
    }
}

@Composable
private fun AgentMock() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(width = 32.dp, height = 14.dp).background(MottyColors.accent, CircleShape))
        for (color in listOf(MottyColors.attention, MottyColors.ok, MottyColors.ok)) {
            Row(
                Modifier.fillMaxWidth().clip(MottyShapes.small).background(MottyColors.card).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).background(color, CircleShape))
                Spacer(Modifier.size(6.dp))
                Box(Modifier.fillMaxWidth(0.7f).height(4.dp).background(MottyColors.textTertiary, CircleShape))
            }
        }
    }
}

@Composable
private fun TerminalMock() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(2) { Box(Modifier.weight(1f).height(56.dp).clip(MottyShapes.small).background(MottyColors.terminal)) }
        }
        repeat(2) {
            Box(Modifier.fillMaxWidth().height(22.dp).clip(MottyShapes.small).background(MottyColors.card))
        }
    }
}
