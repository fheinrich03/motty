package dev.motty.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.motty.input.DpadSide
import dev.motty.input.InputSettings
import dev.motty.input.KeyNotation
import dev.motty.input.QuickKey
import dev.motty.input.Shortcut
import dev.motty.input.ToolbarEntry
import dev.motty.ui.design.AccentSwitch
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.Footnote
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.PrimaryButton
import dev.motty.ui.design.RoundIconButton
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SecondaryButton
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Segment
import dev.motty.ui.design.SegmentPill
import dev.motty.ui.design.SwitchRow
import dev.motty.ui.design.Text
import dev.motty.ui.design.TextAction
import dev.motty.ui.settings.ChoiceRow

/**
 * Settings for the toolbar, shortcut panel and volume keys. Drawn over the terminal in the same
 * window, so the terminal keeps its connection and focus comes back when it closes.
 */
@Composable
fun InputSettingsScreen(
    settings: InputSettings,
    onChange: ((InputSettings) -> InputSettings) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    PageScaffold("Toolbar & shortcuts", onBack = onClose) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            ToolbarSection(settings.toolbar) { toolbar -> onChange { it.copy(toolbar = toolbar) } }

            SectionLabel("D-pad")
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SegmentPill(
                    DpadSide.entries.map { Segment(dpadLabel(it)) },
                    selected = DpadSide.entries.indexOf(settings.dpad),
                    onSelect = { index -> onChange { it.copy(dpad = DpadSide.entries[index]) } },
                )
            }
            Footnote("Slide to send arrows, hold to repeat. Place it where your thumb is.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp))

            PrefixSection(settings.tmuxPrefix) { prefix -> onChange { it.copy(tmuxPrefix = prefix) } }

            VolumeSection(settings, onChange)

            ShortcutsSection(settings) { shortcuts -> onChange { it.copy(shortcuts = shortcuts) } }

            SecondaryButton(
                "Reset keys to defaults",
                { onChange { InputSettings(shortcuts = it.shortcuts) } },
                Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                contentColor = MottyColors.text,
            )
        }
    }
}

@Composable
private fun ToolbarSection(toolbar: List<ToolbarEntry>, onChange: (List<ToolbarEntry>) -> Unit) {
    SectionLabel("Toolbar")
    CardGroup(footer = "Which keys the row shows, in this order. Ctrl and Alt latch for the next key.") {
        toolbar.forEachIndexed { index, entry ->
            if (index > 0) RowDivider()
            ListRow(
                entry.key.label,
                subtitle = entry.key.title,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MoveButton(Icons.Filled.KeyboardArrowUp, "Move ${entry.key.title} up", enabled = index > 0) {
                            onChange(toolbar.swap(index, index - 1))
                        }
                        MoveButton(Icons.Filled.KeyboardArrowDown, "Move ${entry.key.title} down", enabled = index < toolbar.lastIndex) {
                            onChange(toolbar.swap(index, index + 1))
                        }
                        Spacer(Modifier.width(4.dp))
                        AccentSwitch(
                            checked = entry.visible,
                            onCheckedChange = { visible -> onChange(toolbar.toMutableList().also { it[index] = entry.copy(visible = visible) }) },
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun MoveButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    RoundIconButton(
        icon,
        label,
        onClick = { if (enabled) onClick() },
        container = MottyColors.high,
        tint = if (enabled) MottyColors.text else MottyColors.textTertiary,
        size = 32.dp,
        iconSize = 20.dp,
    )
}

private fun <T> List<T>.swap(a: Int, b: Int): List<T> = toMutableList().also {
    val item = it[a]
    it[a] = it[b]
    it[b] = item
}

@Composable
private fun PrefixSection(prefix: String, onChange: (String) -> Unit) {
    var text by rememberSaveable(prefix) { mutableStateOf(prefix) }
    val valid = KeyNotation.parsePrefix(text.trim()) != null
    SectionLabel("tmux prefix")
    Column(Modifier.padding(horizontal = 16.dp)) {
        FilledField(
            value = text,
            onValueChange = { value ->
                text = value
                if (KeyNotation.parsePrefix(value.trim()) != null) onChange(value.trim())
            },
            placeholder = "Prefix key, e.g. C-b or C-a",
            mono = true,
        )
        if (!valid) {
            Text("One key, such as C-b, C-a or C-Space", style = MottyType.rowSubtitle, color = MottyColors.destructive, modifier = Modifier.padding(4.dp))
        }
        Footnote("Used by the tmux shortcuts and by \"Prefix\" in your own. tmux default: C-b.", Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
    }
}

@Composable
private fun VolumeSection(settings: InputSettings, onChange: ((InputSettings) -> InputSettings) -> Unit) {
    SectionLabel("Volume keys")
    val choices = listOf<QuickKey?>(null) + QuickKey.forVolume
    val labels = choices.map { it?.title ?: "Volume" }
    CardGroup(footer = "While the terminal is open. Off: they change the volume.") {
        SwitchRow(
            "Volume keys as terminal keys",
            checked = settings.volumeKeys,
            onCheckedChange = { enabled -> onChange { it.copy(volumeKeys = enabled) } },
        )
        if (settings.volumeKeys) {
            RowDivider()
            ChoiceRow("Volume up", labels, choices.indexOf(settings.volumeUp), onSelect = { index -> onChange { it.copy(volumeUp = choices[index]) } })
            RowDivider()
            ChoiceRow("Volume down", labels, choices.indexOf(settings.volumeDown), onSelect = { index -> onChange { it.copy(volumeDown = choices[index]) } })
        }
    }
}

@Composable
private fun ShortcutsSection(settings: InputSettings, onChange: (List<Shortcut>) -> Unit) {
    SectionLabel("My shortcuts")
    if (settings.shortcuts.isNotEmpty()) {
        CardGroup {
            settings.shortcuts.forEachIndexed { index, shortcut ->
                if (index > 0) RowDivider()
                ListRow(
                    shortcut.label.ifBlank { shortcut.keys },
                    subtitle = shortcut.keys,
                    subtitleMono = true,
                    trailing = {
                        TextAction("Delete", { onChange(settings.shortcuts.filterIndexed { i, _ -> i != index }) }, color = MottyColors.destructive)
                    },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    var label by rememberSaveable { mutableStateOf("") }
    var keys by rememberSaveable { mutableStateOf("") }
    val valid = KeyNotation.parse(keys, settings.prefixSteps) != null
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledField(label, { label = it }, placeholder = "Name")
        FilledField(keys, { keys = it }, placeholder = "Keys, e.g. Prefix c or \"/compact\" Enter", mono = true)
        if (keys.isNotEmpty() && !valid) {
            Text("These keys can't be read.", style = MottyType.rowSubtitle, color = MottyColors.destructive)
        }
        PrimaryButton(
            "Add shortcut",
            onClick = {
                onChange(settings.shortcuts + Shortcut(label.trim(), keys.trim()))
                label = ""
                keys = ""
            },
            enabled = valid,
        )
        Footnote(
            "Shown under \"Mine\" in the shortcut panel. Keys are separated by spaces: Esc, Enter, Tab, Up, " +
                "PgUp, F1, C-c (Ctrl), M-x (Alt), S-Tab (Shift), Prefix (the tmux prefix), and text such as " +
                "/compact or \"two words\".",
        )
    }
}

private fun dpadLabel(side: DpadSide) = when (side) {
    DpadSide.OFF -> "Off"
    DpadSide.LEFT -> "Left"
    DpadSide.RIGHT -> "Right"
}
