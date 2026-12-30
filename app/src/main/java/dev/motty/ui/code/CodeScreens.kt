package dev.motty.ui.code

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.code.ChangeArea
import dev.motty.features.code.Commit
import dev.motty.features.code.DiffLine
import dev.motty.features.code.FileChange
import dev.motty.features.code.FileNode
import dev.motty.nav.CodeTab
import dev.motty.nav.Route
import dev.motty.ui.common.MottyScaffold
import dev.motty.ui.common.SectionHeader
import dev.motty.ui.common.previewToast
import dev.motty.ui.theme.StatusColors

private val AddedColor = Color(0x3329B36B)
private val RemovedColor = Color(0x33E0525A)

/** The code panel behind the terminal's diff button: Browse, Changes, History and Branches. */
@Composable
fun CodePanelScreen(route: Route.Code, onOpen: (Route) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var tab by rememberSaveable(route) { mutableStateOf(route.tab) }
    MottyScaffold(
        route,
        onBack = onBack,
        title = when (tab) {
            CodeTab.BROWSE -> Features.code.repo
            CodeTab.CHANGES -> "Uncommitted changes"
            CodeTab.HISTORY -> "History"
            CodeTab.BRANCHES -> "Branches"
        },
        actions = {
            if (tab == CodeTab.BROWSE) {
                IconButton(onClick = { previewToast(context, "upload files or photos here") }) { Icon(Icons.Filled.Add, contentDescription = "Add") }
            }
        },
        bottomBar = {
            NavigationBar {
                for (option in CodeTab.entries) {
                    NavigationBarItem(
                        selected = tab == option,
                        onClick = { tab = option },
                        icon = {
                            Icon(
                                when (option) {
                                    CodeTab.BROWSE -> Icons.Filled.FolderOpen
                                    CodeTab.CHANGES -> Icons.Filled.Difference
                                    CodeTab.HISTORY -> Icons.Filled.History
                                    CodeTab.BRANCHES -> Icons.Filled.AccountTree
                                },
                                contentDescription = null,
                            )
                        },
                        label = { Text(option.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                CodeTab.BROWSE -> BrowseTab(onOpen)
                CodeTab.CHANGES -> ChangesTab(onOpen)
                CodeTab.HISTORY -> HistoryTab(onOpen)
                CodeTab.BRANCHES -> BranchesTab()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowseTab(onOpen: (Route) -> Unit) {
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize()) {
        items(Features.code.tree, key = { it.path }) { node -> TreeRow(node, onOpen) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TreeRow(node: FileNode, onOpen: (Route) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val alpha = if (node.ignored) 0.45f else 1f
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (!node.directory) onOpen(Route.FileSource(node.path)) },
                    onLongClick = { menu = true },
                )
                .padding(start = (16 + node.depth * 20).dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (node.directory) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = alpha),
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                node.name,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                fontWeight = if (node.directory) FontWeight.Medium else FontWeight.Normal,
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            for (action in listOfNotNull("Download", "Copy path", "Rename", "Delete", if (node.directory) "Upload here" else null)) {
                DropdownMenuItem(text = { Text(action) }, onClick = {
                    menu = false
                    previewToast(context, "${action.lowercase()} ${node.name}")
                })
            }
        }
    }
}

@Composable
private fun ChangesTab(onOpen: (Route) -> Unit) {
    val code = Features.code
    val changes = code.changes
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            val staged = changes.count { it.area == ChangeArea.STAGED }
            val unstaged = changes.count { it.area == ChangeArea.UNSTAGED }
            val untracked = changes.count { it.area == ChangeArea.UNTRACKED }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "${code.branch} · $staged staged · $unstaged unstaged · $untracked untracked",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("+${changes.sumOf { it.added }}", color = StatusColors.ok, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(6.dp))
                Text("−${changes.sumOf { it.removed }}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            }
        }
        for (area in ChangeArea.entries) {
            val list = changes.filter { it.area == area }
            if (list.isEmpty()) continue
            item(key = "area-$area") {
                SectionHeader(area.label) { Text(list.size.toString(), style = MaterialTheme.typography.labelMedium) }
            }
            items(list, key = { "${area.name}-${it.path}" }) { change ->
                ChangeRow(change, onClick = { onOpen(Route.DiffFile(change.path)) }, onStage = { code.stage(change.path, it) })
            }
        }
    }
}

@Composable
private fun ChangeRow(change: FileChange, onClick: () -> Unit, onStage: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
            Text(change.kind.letter, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(change.name, style = MaterialTheme.typography.bodyLarge)
            Text(change.folder, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("+${change.added}", color = StatusColors.ok, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.width(6.dp))
        if (change.removed > 0) Text("−${change.removed}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
        val staged = change.area == ChangeArea.STAGED
        IconButton(onClick = { onStage(!staged) }) {
            Icon(if (staged) Icons.Filled.Remove else Icons.Filled.Add, contentDescription = if (staged) "Unstage" else "Stage")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryTab(onOpen: (Route) -> Unit) {
    var selected by remember { mutableStateOf<Commit?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        items(Features.code.history, key = { it.sha }) { commit ->
            Column(Modifier.fillMaxWidth().clickable { selected = commit }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(commit.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${commit.sha} · ${commit.author} · ${commit.ago}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    selected?.let { commit ->
        ModalBottomSheet(onDismissRequest = { selected = null }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(commit.title, style = MaterialTheme.typography.titleMedium)
                Text("${commit.sha} · ${commit.author} · ${commit.ago}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                Text("+${commit.added} −${commit.removed} in ${commit.files.size} file(s)", style = MaterialTheme.typography.bodyMedium)
                for (file in commit.files) Text(file, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = {
                    selected = null
                    onOpen(Route.DiffFile(commit.files.first()))
                }) { Text("View changes") }
            }
        }
    }
}

@Composable
private fun BranchesTab() {
    LazyColumn(Modifier.fillMaxSize()) {
        items(Features.code.branches, key = { it.name }) { branch ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AccountTree, contentDescription = null, tint = if (branch.current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(branch.name, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge)
                        if (branch.current) {
                            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
                                Text("current", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }
                    Text(
                        listOfNotNull("↑${branch.ahead} ↓${branch.behind}", branch.pr).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                branch.ci?.let { ci ->
                    val color = when (ci) {
                        "passing" -> StatusColors.ok
                        "failing" -> MaterialTheme.colorScheme.error
                        else -> StatusColors.busy
                    }
                    Text(ci, color = color, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** One file's diff: line numbers, removed over added lines, Viewed and wrap. */
@Composable
fun DiffFileScreen(route: Route.DiffFile, onBack: () -> Unit) {
    val context = LocalContext.current
    var viewed by rememberSaveable { mutableStateOf(false) }
    var wrap by rememberSaveable { mutableStateOf(false) }
    var selectedLine by remember { mutableIntStateOf(-1) }
    val lines = Features.code.diff(route.path)
    MottyScaffold(
        route,
        onBack = onBack,
        title = route.path.substringAfterLast('/'),
        actions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = viewed, onCheckedChange = { viewed = it })
                Text("Viewed", style = MaterialTheme.typography.labelLarge)
            }
            IconToggleButton(checked = wrap, onCheckedChange = { wrap = it }) { Icon(Icons.AutoMirrored.Filled.WrapText, contentDescription = "Wrap lines") }
        },
        bottomBar = {
            if (selectedLine >= 0) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${route.path.substringAfterLast('/')}#L$selectedLine", fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                        TextButton(onClick = { previewToast(context, "comment on line $selectedLine for the agent") }) { Text("Comment") }
                        IconButton(onClick = { previewToast(context, "copy the line") }) { Icon(Icons.Filled.ContentCopy, contentDescription = "Copy") }
                        IconButton(onClick = { selectedLine = -1 }) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(route.path, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            val scroll = rememberScrollState()
            LazyColumn(Modifier.fillMaxSize().then(if (wrap) Modifier else Modifier.horizontalScroll(scroll))) {
                itemsIndexed(lines) { _, line -> DiffRow(line, wrap) { selectedLine = it } }
            }
        }
    }
}

@Composable
private fun DiffRow(line: DiffLine, wrap: Boolean, onNumber: (Int) -> Unit) {
    val (old, new, text, background) = when (line) {
        is DiffLine.Hunk -> DiffCells("", "", line.header, MaterialTheme.colorScheme.surfaceContainerHigh)
        is DiffLine.Context -> DiffCells(line.old.toString(), line.new.toString(), "  ${line.text}", Color.Transparent)
        is DiffLine.Added -> DiffCells("", line.new.toString(), "+ ${line.text}", AddedColor)
        is DiffLine.Removed -> DiffCells(line.old.toString(), "", "- ${line.text}", RemovedColor)
    }
    Row(Modifier.background(background).padding(vertical = 1.dp), verticalAlignment = Alignment.Top) {
        val number = new.ifEmpty { old }
        Text(
            old.padStart(4),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clickable(enabled = number.isNotEmpty()) { onNumber(number.toInt()) },
        )
        Text(
            new.padStart(5),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clickable(enabled = number.isNotEmpty()) { onNumber(number.toInt()) },
        )
        Text(
            " $text",
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            softWrap = wrap,
            modifier = if (wrap) Modifier.weight(1f) else Modifier,
        )
    }
}

private data class DiffCells(val old: String, val new: String, val text: String, val background: Color)

/** A file from Browse, with line numbers and wrap. */
@Composable
fun FileSourceScreen(route: Route.FileSource, onBack: () -> Unit) {
    var wrap by rememberSaveable { mutableStateOf(false) }
    val lines = Features.code.source(route.path).lines()
    MottyScaffold(
        route,
        onBack = onBack,
        title = route.path.substringAfterLast('/'),
        actions = {
            IconToggleButton(checked = wrap, onCheckedChange = { wrap = it }) { Icon(Icons.AutoMirrored.Filled.WrapText, contentDescription = "Wrap lines") }
        },
    ) { padding ->
        val scroll = rememberScrollState()
        LazyColumn(Modifier.fillMaxSize().padding(padding).then(if (wrap) Modifier else Modifier.horizontalScroll(scroll))) {
            itemsIndexed(lines) { index, line ->
                Row {
                    Text(
                        (index + 1).toString().padStart(4),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("  $line", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, softWrap = wrap)
                }
            }
        }
    }
}
