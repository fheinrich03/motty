package dev.motty.ui.code

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Difference
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Upload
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.motty.features.Features
import dev.motty.features.code.Branch
import dev.motty.features.code.ChangeArea
import dev.motty.features.code.Commit
import dev.motty.features.code.DiffLine
import dev.motty.features.code.FileChange
import dev.motty.features.code.FileNode
import dev.motty.nav.CodeTab
import dev.motty.nav.Route
import dev.motty.ui.design.AccentCheckbox
import dev.motty.ui.design.Badge
import dev.motty.ui.design.ChangeBadge
import dev.motty.ui.design.CodeColors
import dev.motty.ui.design.DiffStat
import dev.motty.ui.design.FloatingBar
import dev.motty.ui.design.FloatingTabPill
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottySheet
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PanelScaffold
import dev.motty.ui.design.PanelSection
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.SecondaryButton
import dev.motty.ui.design.Segment
import dev.motty.ui.design.Text
import dev.motty.ui.design.TextAction
import dev.motty.ui.design.ToggleIconButton
import dev.motty.ui.design.previewToast

/** What each tab is called (also its content description) and its icon in the floating pill. */
private val CodeTab.title: String
    get() = when (this) {
        CodeTab.BROWSE -> "Files"
        CodeTab.CHANGES -> "Changes"
        CodeTab.HISTORY -> "History"
        CodeTab.BRANCHES -> "Branches"
    }

private val CodeTab.icon: ImageVector
    get() = when (this) {
        CodeTab.BROWSE -> Icons.Outlined.AccountTree
        CodeTab.CHANGES -> Icons.Outlined.Difference
        CodeTab.HISTORY -> Icons.Outlined.History
        CodeTab.BRANCHES -> Icons.AutoMirrored.Outlined.CallSplit
    }

/** Room under the lists so the floating tab pill doesn't cover the last row. */
private val PillClearance = PaddingValues(bottom = 96.dp)

/**
 * The code panel behind the terminal's diff button, laid out like a sheet: Files, Changes,
 * History and Branches, switched by icon tabs on a floating pill at the bottom.
 */
@Composable
fun CodePanelScreen(route: Route.Code, onOpen: (Route) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val code = Features.code
    var tab by rememberSaveable(route) { mutableStateOf(route.tab) }
    PanelScaffold(
        title = when (tab) {
            CodeTab.BROWSE -> code.repo
            CodeTab.CHANGES -> "Uncommitted changes"
            CodeTab.HISTORY -> "History"
            CodeTab.BRANCHES -> "Branches"
        },
        icon = tab.icon,
        onBack = onBack,
        preview = true,
        actions = {
            if (tab == CodeTab.BROWSE) HeaderIconButton(Icons.Outlined.Add, "Add", { previewToast(context, "upload files or photos here") })
        },
        subtitle = when (tab) {
            CodeTab.BROWSE -> {
                { MetaText(code.repo) }
            }
            CodeTab.CHANGES -> {
                { ChangesSummary() }
            }
            else -> null
        },
        bottom = {
            FloatingTabPill(
                options = CodeTab.entries.map { Segment(it.title, it.icon) },
                selected = CodeTab.entries.indexOf(tab),
                onSelect = { tab = CodeTab.entries[it] },
            )
        },
    ) {
        when (tab) {
            CodeTab.BROWSE -> BrowseTab(onOpen)
            CodeTab.CHANGES -> ChangesTab(onOpen)
            CodeTab.HISTORY -> HistoryTab(onOpen)
            CodeTab.BRANCHES -> BranchesTab()
        }
    }
}

@Composable
private fun ChangesSummary() {
    val code = Features.code
    val changes = code.changes
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Outlined.CallSplit, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        val unstaged = changes.count { it.area != ChangeArea.STAGED }
        MetaText("${code.branch} · $unstaged not staged", Modifier.weight(1f))
        DiffStat(changes.sumOf { it.added }, changes.sumOf { it.removed })
    }
}

@Composable
private fun BrowseTab(onOpen: (Route) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PillClearance) {
        items(Features.code.tree, key = { it.path }) { node -> TreeRow(node, onOpen) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TreeRow(node: FileNode, onOpen: (Route) -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val alpha = if (node.ignored) 0.45f else 1f
    fun run(action: String) {
        menu = false
        previewToast(context, "$action ${node.name}")
    }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (!node.directory) onOpen(Route.FileSource(node.path)) },
                    onLongClick = { menu = true },
                )
                .padding(start = (12 + node.depth * 20).dp, end = 18.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (node.directory) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(18.dp))
            } else {
                Spacer(Modifier.width(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                if (node.directory) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile,
                contentDescription = null,
                tint = (if (node.directory) MottyColors.folder else MottyColors.textSecondary).copy(alpha = alpha),
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                node.name,
                style = MottyType.rowTitle,
                color = MottyColors.text.copy(alpha = alpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
            PopoverItem("Download", { run("download") }, Icons.Outlined.Download)
            PopoverItem("Copy path", { run("copy the path of") }, Icons.Outlined.ContentCopy)
            PopoverItem("Rename…", { run("rename") }, Icons.Outlined.Edit)
            if (node.directory) PopoverItem("Upload here", { run("upload into") }, Icons.Outlined.Upload)
            PopoverGap()
            PopoverItem("Delete", { run("delete") }, Icons.Outlined.DeleteOutline, destructive = true)
        }
    }
}

@Composable
private fun ChangesTab(onOpen: (Route) -> Unit) {
    val code = Features.code
    val changes = code.changes
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PillClearance) {
        for (area in ChangeArea.entries) {
            val list = changes.filter { it.area == area }
            if (list.isEmpty()) continue
            item(key = "area-$area") { PanelSection(if (area == ChangeArea.UNSTAGED) "Not staged" else area.label, count = list.size) }
            items(list, key = { "${area.name}-${it.path}" }) { change ->
                ChangeRow(change, onClick = { onOpen(Route.DiffFile(change.path)) }, onStage = { code.stage(change.path, it) })
            }
        }
    }
}

@Composable
private fun ChangeRow(change: FileChange, onClick: () -> Unit, onStage: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 18.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChangeBadge(change.kind.letter)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(change.name, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (change.folder.isNotEmpty()) {
                Text(change.folder, style = MottyType.rowSubtitle, color = MottyColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        DiffStat(change.added, change.removed)
        val staged = change.area == ChangeArea.STAGED
        HeaderIconButton(
            if (staged) Icons.Outlined.Remove else Icons.Outlined.Add,
            if (staged) "Unstage" else "Stage",
            { onStage(!staged) },
            tint = MottyColors.textSecondary,
        )
    }
}

@Composable
private fun HistoryTab(onOpen: (Route) -> Unit) {
    var selected by remember { mutableStateOf<Commit?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PillClearance) {
        items(Features.code.history, key = { it.sha }) { commit ->
            Column(Modifier.fillMaxWidth().clickable { selected = commit }.padding(horizontal = 18.dp, vertical = 10.dp)) {
                Text(commit.title, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MetaText("${commit.sha} · ${commit.author} · ${commit.ago}", Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    DiffStat(commit.added, commit.removed)
                }
            }
        }
    }
    selected?.let { commit ->
        MottySheet(onDismissRequest = { selected = null }, fullHeight = false) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(commit.title, color = MottyColors.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                MetaText("${commit.sha} · ${commit.author} · ${commit.ago}")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DiffStat(commit.added, commit.removed)
                    Spacer(Modifier.width(8.dp))
                    Text("in ${commit.files.size} file(s)", style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
                }
                for (file in commit.files) MetaText(file, color = MottyColors.text)
                Spacer(Modifier.size(4.dp))
                SecondaryButton("View changes", {
                    selected = null
                    onOpen(Route.DiffFile(commit.files.first()))
                })
            }
        }
    }
}

@Composable
private fun BranchesTab() {
    val branches = Features.code.branches
    val pullRequests = branches.filter { it.pr != null }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PillClearance) {
        item(key = "local") { PanelSection("Local", count = branches.size) }
        items(branches, key = { "local-${it.name}" }) { branch -> LocalBranchRow(branch) }
        if (pullRequests.isNotEmpty()) {
            item(key = "pulls") { PanelSection("Pull requests", count = pullRequests.size) }
            items(pullRequests, key = { "pr-${it.name}" }) { branch -> PullRequestRow(branch) }
        }
    }
}

@Composable
private fun LocalBranchRow(branch: Branch) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.AutoMirrored.Outlined.CallSplit,
            contentDescription = null,
            tint = if (branch.current) MottyColors.accent else MottyColors.textSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(branch.name, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (branch.current) Badge("current", Modifier.padding(start = 8.dp))
            }
            MetaText("↑${branch.ahead} ↓${branch.behind}")
        }
    }
}

@Composable
private fun PullRequestRow(branch: Branch) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.AccountTree, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(branch.pr.orEmpty().substringAfter(' '), style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            MetaText("${branch.pr.orEmpty().substringBefore(' ')} · ${branch.name} → main")
        }
        when (val ci = branch.ci) {
            "passing" -> Icon(Icons.Filled.CheckCircle, contentDescription = "CI passing", tint = MottyColors.ok, modifier = Modifier.size(20.dp))
            "failing" -> Icon(Icons.Filled.Cancel, contentDescription = "CI failing", tint = MottyColors.destructive, modifier = Modifier.size(20.dp))
            null -> Unit
            else -> MetaText(ci, color = MottyColors.busy)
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
    val name = route.path.substringAfterLast('/')
    PanelScaffold(
        title = name,
        icon = Icons.Outlined.Difference,
        onBack = onBack,
        preview = true,
        actions = {
            AccentCheckbox(checked = viewed, onCheckedChange = { viewed = it })
            Text("Viewed", style = MottyType.rowSubtitle, color = MottyColors.textSecondary)
            ToggleIconButton(Icons.AutoMirrored.Outlined.WrapText, "Wrap lines", checked = wrap, onCheckedChange = { wrap = it })
        },
        subtitle = { MetaText(route.path) },
        bottom = {
            if (selectedLine >= 0) {
                FloatingBar {
                    MetaText("$name#L$selectedLine", Modifier.weight(1f).padding(start = 10.dp), color = MottyColors.text)
                    TextAction("Comment", { previewToast(context, "comment on line $selectedLine for the agent") })
                    HeaderIconButton(Icons.Outlined.ContentCopy, "Copy", { previewToast(context, "copy the line") })
                    HeaderIconButton(Icons.Filled.Close, "Close", { selectedLine = -1 })
                }
            }
        },
    ) {
        val scroll = rememberScrollState()
        LazyColumn(
            Modifier.fillMaxSize().background(MottyColors.terminal).then(if (wrap) Modifier else Modifier.horizontalScroll(scroll)),
            contentPadding = PillClearance,
        ) {
            itemsIndexed(lines) { _, line -> DiffRow(line, wrap) { selectedLine = it } }
        }
    }
}

@Composable
private fun DiffRow(line: DiffLine, wrap: Boolean, onNumber: (Int) -> Unit) {
    val cells = when (line) {
        is DiffLine.Hunk -> DiffCells("", "", line.header, MottyColors.card, Color.Transparent, MottyColors.textSecondary)
        is DiffLine.Context -> DiffCells(line.old.toString(), line.new.toString(), line.text, Color.Transparent, Color.Transparent, CodeColors.code)
        is DiffLine.Added -> DiffCells("", line.new.toString(), line.text, CodeColors.addedLine, CodeColors.addedGutter, CodeColors.code)
        is DiffLine.Removed -> DiffCells(line.old.toString(), "", line.text, CodeColors.removedLine, CodeColors.removedGutter, CodeColors.code)
    }
    val number = cells.new.ifEmpty { cells.old }
    Row(Modifier.height(IntrinsicSize.Min).background(cells.background), verticalAlignment = Alignment.Top) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(cells.gutter))
        Text(
            number.padStart(5),
            style = MottyType.meta,
            color = CodeColors.lineNumber,
            modifier = Modifier.clickable(enabled = number.isNotEmpty()) { onNumber(number.toInt()) }.padding(vertical = 2.dp),
        )
        Text(
            "  ${cells.text}",
            style = MottyType.meta,
            color = cells.textColor,
            softWrap = wrap,
            modifier = (if (wrap) Modifier.weight(1f) else Modifier).padding(end = 12.dp, top = 2.dp, bottom = 2.dp),
        )
    }
}

private data class DiffCells(val old: String, val new: String, val text: String, val background: Color, val gutter: Color, val textColor: Color)

/** A file from Files, with line numbers and wrap. */
@Composable
fun FileSourceScreen(route: Route.FileSource, onBack: () -> Unit) {
    var wrap by rememberSaveable { mutableStateOf(false) }
    val lines = Features.code.source(route.path).lines()
    PanelScaffold(
        title = route.path.substringAfterLast('/'),
        icon = Icons.AutoMirrored.Outlined.InsertDriveFile,
        onBack = onBack,
        preview = true,
        actions = { ToggleIconButton(Icons.AutoMirrored.Outlined.WrapText, "Wrap lines", checked = wrap, onCheckedChange = { wrap = it }) },
        subtitle = { MetaText(route.path) },
    ) {
        val scroll = rememberScrollState()
        LazyColumn(Modifier.fillMaxSize().background(MottyColors.terminal).then(if (wrap) Modifier else Modifier.horizontalScroll(scroll))) {
            itemsIndexed(lines) { index, line ->
                Row(Modifier.padding(vertical = 1.dp)) {
                    Text((index + 1).toString().padStart(5), style = MottyType.meta, color = CodeColors.lineNumber)
                    Text("  $line", style = MottyType.meta, color = CodeColors.code, softWrap = wrap, modifier = Modifier.padding(end = 12.dp))
                }
            }
        }
    }
}
