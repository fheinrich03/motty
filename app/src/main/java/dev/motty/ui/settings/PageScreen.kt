package dev.motty.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.nav.Route
import dev.motty.nav.Status
import dev.motty.ui.common.GroupDivider
import dev.motty.ui.common.MottyScaffold
import dev.motty.ui.common.PreviewNote
import dev.motty.ui.common.SectionHeader
import dev.motty.ui.common.SettingsGroup
import dev.motty.ui.common.SettingsRow
import dev.motty.ui.common.toast

/** A settings page drawn from [pageSections]. */
@Composable
fun SettingsPageScreen(route: Route.SettingsPage, actions: PageActions, onBack: () -> Unit) {
    val page = route.page
    val sections = pageSections(page)
    MottyScaffold(route, onBack = onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (page.status == Status.PARTLY) {
                item { PreviewNote("Rows marked Preview are samples; the others work.") }
            }
            itemsIndexed(sections) { _, section ->
                if (section.title != null) SectionHeader(section.title) else Spacer(Modifier.height(12.dp))
                SettingsGroup(footer = section.footer) {
                    section.rows.forEachIndexed { index, row ->
                        if (index > 0) GroupDivider()
                        PageRowView(row, actions, tagFakes = page.status == Status.PARTLY)
                    }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

@Composable
private fun PageRowView(row: PageRow, actions: PageActions, tagFakes: Boolean) {
    when (row) {
        is PageRow.Toggle -> {
            val checked = PreviewSettings.values[row.key] as? Boolean ?: row.default
            SettingsRow(
                row.label,
                icon = row.icon,
                subtitle = row.hint,
                preview = tagFakes,
                onClick = null,
                trailing = { Switch(checked = checked, onCheckedChange = { PreviewSettings.values[row.key] = it }) },
            )
        }
        is PageRow.Choice -> {
            val selected = PreviewSettings.values[row.key] as? Int ?: row.default
            var open by remember { mutableStateOf(false) }
            Box {
                SettingsRow(
                    row.label,
                    icon = row.icon,
                    value = row.options.getOrElse(selected) { "" },
                    preview = tagFakes,
                    onClick = { open = true },
                )
                DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.align(Alignment.TopEnd)) {
                    row.options.forEachIndexed { index, option ->
                        DropdownMenuItem(text = { Text(option) }, onClick = {
                            PreviewSettings.values[row.key] = index
                            open = false
                        })
                    }
                }
            }
        }
        is PageRow.Nav -> SettingsRow(
            row.label,
            icon = row.icon,
            value = row.value,
            preview = tagFakes && !row.real,
            onClick = { row.open(actions) },
        )
        is PageRow.Info -> SettingsRow(row.label, icon = row.icon, value = row.value)
        is PageRow.Action -> SettingsRow(
            row.label,
            icon = row.icon,
            preview = tagFakes,
            titleColor = if (row.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            onClick = { row.run(actions) },
            trailing = {},
        )
        is PageRow.Code -> CodeBlock(row.lines)
        is PageRow.Paragraph -> Text(
            row.text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** Shell lines with a button that copies them. */
@Composable
fun CodeBlock(lines: List<String>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(12.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.medium)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f).padding(top = 4.dp)) {
            for (line in lines) {
                Text(
                    "$ $line",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
        IconButton(onClick = {
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("commands", lines.joinToString("\n")))
            toast(context, "Copied")
        }) {
            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy")
        }
    }
}
