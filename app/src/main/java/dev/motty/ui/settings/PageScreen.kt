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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.motty.nav.Route
import dev.motty.ui.design.AccentSwitch
import dev.motty.ui.design.CardGroup
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.ListRow
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PageScaffold
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SectionLabel
import dev.motty.ui.design.Text
import dev.motty.ui.design.toast

/**
 * A settings page drawn from [pageSections]. Entries without effect yet carry the "Not active
 * yet" label and their switches and choices are disabled.
 */
@Composable
fun SettingsPageScreen(route: Route.SettingsPage, actions: PageActions, onBack: () -> Unit) {
    val sections = pageSections(route.page)
    PageScaffold(route.title, onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            PageSectionsView(sections, actions)
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** The sections of a page, one card each; a plain column, so every row is laid out at once. */
@Composable
fun PageSectionsView(sections: List<PageSection>, actions: PageActions) {
    for (section in sections) {
        if (section.title != null) SectionLabel(section.title) else Spacer(Modifier.height(12.dp))
        CardGroup(footer = section.footer) {
            section.rows.forEachIndexed { index, row ->
                if (index > 0) RowDivider()
                PageRowView(row, actions)
            }
        }
    }
}

@Composable
private fun PageRowView(row: PageRow, actions: PageActions) {
    when (row) {
        is PageRow.Toggle -> {
            val setting = row.setting
            if (setting != null) {
                ListRow(
                    row.label,
                    icon = row.icon,
                    subtitle = row.hint,
                    onClick = { setting.value = !setting.value },
                    trailing = { AccentSwitch(checked = setting.value, onCheckedChange = { setting.value = it }) },
                )
            } else {
                ListRow(
                    row.label,
                    icon = row.icon,
                    subtitle = row.hint,
                    inactive = true,
                    trailing = { AccentSwitch(checked = row.shown, onCheckedChange = null) },
                )
            }
        }
        is PageRow.Choice -> {
            val setting = row.setting
            if (setting != null) {
                ChoiceRow(row.label, row.options, selected = setting.value, onSelect = { setting.value = it }, icon = row.icon)
            } else {
                ListRow(row.label, icon = row.icon, value = row.options.getOrElse(row.shown) { "" }, inactive = true)
            }
        }
        is PageRow.Nav -> ListRow(
            row.label,
            icon = row.icon,
            value = row.value,
            inactive = !row.active,
            onClick = { row.open(actions) },
        )
        is PageRow.Info -> ListRow(row.label, icon = row.icon, value = row.value)
        is PageRow.Action -> ListRow(
            row.label,
            icon = row.icon,
            iconTint = if (row.destructive) MottyColors.destructive else MottyColors.accent,
            inactive = !row.active,
            titleColor = if (row.destructive) MottyColors.destructive else MottyColors.accent,
            onClick = { row.run(actions) },
            trailing = {},
        )
        is PageRow.Code -> CodeBlock(row.lines)
        is PageRow.Slot -> row.content()
        is PageRow.Paragraph -> Text(
            row.text,
            style = MottyType.rowSubtitle,
            color = MottyColors.textSecondary,
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** A row showing the chosen option on the right; a tap opens a popover with a check at the current one. */
@Composable
fun ChoiceRow(
    label: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    preview: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ListRow(
            label,
            icon = icon,
            value = options.getOrElse(selected) { "" },
            preview = preview,
            onClick = { open = true },
        )
        Box(Modifier.align(Alignment.TopEnd)) {
            PopoverMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEachIndexed { index, option ->
                    PopoverItem(option, {
                        onSelect(index)
                        open = false
                    }, icon = if (index == selected) Icons.Filled.Check else null)
                }
            }
        }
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
            .clip(MottyShapes.small)
            .background(MottyColors.terminal)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f).padding(top = 4.dp)) {
            for (line in lines) {
                Text("$ $line", style = MottyType.meta, color = MottyColors.text, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
        HeaderIconButton(Icons.Outlined.ContentCopy, "Copy", {
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("commands", lines.joinToString("\n")))
            toast(context, "Copied")
        }, tint = MottyColors.textSecondary)
    }
}
