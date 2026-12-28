package dev.motty.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.input.DpadSide
import dev.motty.input.InputSettings
import dev.motty.input.KeyNotation
import dev.motty.input.QuickKey
import dev.motty.input.Shortcut
import dev.motty.input.ToolbarEntry

/**
 * Settings for the toolbar, shortcut panel and volume keys. Drawn over the terminal in the same
 * window, so the terminal keeps its connection and focus comes back when it closes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InputSettingsScreen(
    settings: InputSettings,
    onChange: ((InputSettings) -> InputSettings) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Keys and shortcuts") },
                navigationIcon = { TextButton(onClick = onClose) { Text("Done") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ToolbarSection(settings.toolbar) { toolbar -> onChange { it.copy(toolbar = toolbar) } }
            HorizontalDivider()

            Section("D-pad", "Slide to send arrows, hold to repeat. Place it where your thumb is.")
            ChoiceRow(DpadSide.entries, settings.dpad, ::dpadLabel) { side ->
                onChange { it.copy(dpad = side) }
            }
            HorizontalDivider()

            PrefixSection(settings.tmuxPrefix) { prefix -> onChange { it.copy(tmuxPrefix = prefix) } }
            HorizontalDivider()

            VolumeSection(settings, onChange)
            HorizontalDivider()

            ShortcutsSection(settings) { shortcuts -> onChange { it.copy(shortcuts = shortcuts) } }
            HorizontalDivider()

            OutlinedButton(onClick = { onChange { InputSettings(shortcuts = it.shortcuts) } }) {
                Text("Reset keys to defaults")
            }
        }
    }
}

@Composable
private fun Section(title: String, hint: String? = null) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (hint != null) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ToolbarSection(toolbar: List<ToolbarEntry>, onChange: (List<ToolbarEntry>) -> Unit) {
    Section("Toolbar", "Which keys the row shows, in this order. Ctrl and Alt latch for the next key.")
    toolbar.forEachIndexed { index, entry ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = entry.visible,
                onCheckedChange = { visible -> onChange(toolbar.toMutableList().also { it[index] = entry.copy(visible = visible) }) },
            )
            Text(entry.key.label, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(end = 12.dp))
            Text(entry.key.title, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(enabled = index > 0, onClick = { onChange(toolbar.swap(index, index - 1)) }) { Text("↑") }
            TextButton(enabled = index < toolbar.lastIndex, onClick = { onChange(toolbar.swap(index, index + 1)) }) { Text("↓") }
        }
    }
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
    Section("tmux prefix", "Used by the tmux shortcuts and by \"Prefix\" in your own. tmux default: C-b.")
    OutlinedTextField(
        value = text,
        onValueChange = { value ->
            text = value
            if (KeyNotation.parsePrefix(value.trim()) != null) onChange(value.trim())
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Prefix key, e.g. C-b or C-a") },
        singleLine = true,
        isError = !valid,
        supportingText = { if (!valid) Text("One key, such as C-b, C-a or C-Space") },
    )
}

@Composable
private fun VolumeSection(settings: InputSettings, onChange: ((InputSettings) -> InputSettings) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(
            value = settings.volumeKeys,
            role = Role.Switch,
            onValueChange = { enabled -> onChange { it.copy(volumeKeys = enabled) } },
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Section("Volume keys as terminal keys", "While the terminal is open. Off: they change the volume.")
        }
        Switch(checked = settings.volumeKeys, onCheckedChange = null)
    }
    if (!settings.volumeKeys) return
    val choices = listOf<QuickKey?>(null) + QuickKey.forVolume
    val label: (QuickKey?) -> String = { it?.title ?: "Volume" }
    Text("Volume up", style = MaterialTheme.typography.labelLarge)
    ChoiceRow(choices, settings.volumeUp, label) { key -> onChange { it.copy(volumeUp = key) } }
    Text("Volume down", style = MaterialTheme.typography.labelLarge)
    ChoiceRow(choices, settings.volumeDown, label) { key -> onChange { it.copy(volumeDown = key) } }
}

@Composable
private fun ShortcutsSection(settings: InputSettings, onChange: (List<Shortcut>) -> Unit) {
    Section(
        "My shortcuts",
        "Shown under \"Mine\" in the shortcut panel. Keys are separated by spaces: Esc, Enter, Tab, Up, " +
            "PgUp, F1, C-c (Ctrl), M-x (Alt), S-Tab (Shift), Prefix (the tmux prefix), and text such as " +
            "/compact or \"two words\".",
    )
    settings.shortcuts.forEachIndexed { index, shortcut ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(shortcut.label.ifBlank { shortcut.keys })
                Text(shortcut.keys, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { onChange(settings.shortcuts.filterIndexed { i, _ -> i != index }) }) { Text("Delete") }
        }
    }
    var label by rememberSaveable { mutableStateOf("") }
    var keys by rememberSaveable { mutableStateOf("") }
    val valid = KeyNotation.parse(keys, settings.prefixSteps) != null
    OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
    OutlinedTextField(
        keys, { keys = it }, Modifier.fillMaxWidth(),
        label = { Text("Keys, e.g. Prefix c or \"/compact\" Enter") },
        singleLine = true,
        isError = keys.isNotEmpty() && !valid,
    )
    OutlinedButton(
        enabled = valid,
        onClick = {
            onChange(settings.shortcuts + Shortcut(label.trim(), keys.trim()))
            label = ""
            keys = ""
        },
    ) { Text("Add shortcut") }
}

private fun dpadLabel(side: DpadSide) = when (side) {
    DpadSide.OFF -> "Off"
    DpadSide.LEFT -> "Left"
    DpadSide.RIGHT -> "Right"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceRow(choices: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (choice in choices) {
            FilterChip(selected = choice == selected, onClick = { onSelect(choice) }, label = { Text(label(choice)) })
        }
    }
}
