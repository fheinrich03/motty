package dev.motty.ui.agents

import android.content.Context
import android.content.ContextWrapper
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.IndeterminateCheckBox
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Difference
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.motty.data.AppSettings
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.chat.Attachment
import dev.motty.features.chat.AttachmentSource
import dev.motty.features.chat.Attachments
import dev.motty.features.chat.ChatTarget
import dev.motty.features.chat.LiveChat
import dev.motty.features.chat.LiveItem
import dev.motty.features.chat.PendingMessage
import dev.motty.features.chat.PendingState
import dev.motty.features.chat.ToolResult
import dev.motty.nav.Route
import dev.motty.ui.design.BlockSurface
import dev.motty.ui.design.CodeColors
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.FloatingBar
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PillChip
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.RoundIconButton
import dev.motty.ui.design.SecondaryButton
import dev.motty.ui.design.Spinner
import dev.motty.ui.design.Text
import dev.motty.ui.design.TextAction
import dev.motty.ui.design.toast
import dev.motty.ui.voice.DictationBar
import dev.motty.ui.voice.DictationPrompts
import dev.motty.ui.voice.rememberDictation
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Text of messages in Chat View, in the size chosen under Settings › Appearance. */
private val ChatBody: TextStyle
    get() {
        val size = AppSettings.chatTextSize.label.toFloat()
        return TextStyle(fontSize = size.sp, lineHeight = (size + 6).sp)
    }

/** Settings › Chat View › Tool calls: which tool cards the transcript shows; plans always stay. */
private fun visibleItems(items: List<LiveItem>, toolCalls: Int): List<LiveItem> = when (toolCalls) {
    AppSettings.TOOL_CALLS_HIDE_ALL -> items.filter { it !is LiveItem.Tool || it.name == "TodoWrite" }
    AppSettings.TOOL_CALLS_HIDE_SUCCESSFUL -> items.filter { it !is LiveItem.Tool || it.name == "TodoWrite" || it.result?.isError != false }
    else -> items
}

/**
 * Chat View for a Claude Code session: its transcript from motty-host as messages, tool cards
 * and plans, an approval bar while it waits for permission, and a composer that types into its
 * tmux or herdr pane. Polls while visible; a push wake fetches at once.
 */
@Composable
fun LiveChatScreen(target: ChatTarget, actions: ChatActions) {
    val context = LocalContext.current
    val chat = remember(target) { LiveChat.get(context, target) }
    val scope = rememberCoroutineScope()
    val lifecycle = remember(context) { context.findActivity()?.lifecycle }
    LaunchedEffect(chat, lifecycle) {
        if (lifecycle != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { chat.run() } else chat.run()
    }
    DisposableEffect(chat) { onDispose { chat.close() } }
    chat.notice?.let { message ->
        LaunchedEffect(message) {
            toast(context, message)
            chat.notice = null
        }
    }
    val page = chat.page
    Column(Modifier.fillMaxSize().background(MottyColors.background).safeDrawingPadding().imePadding()) {
        LiveChatHeader(chat, actions)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !chat.loaded && chat.error == null -> Spinner(Modifier.align(Alignment.Center), size = 24.dp)
                !chat.loaded -> ChatProblem("Couldn't load this chat: ${chat.error}", actions, onRetry = chat::refreshSoon)
                page != null && !page.found -> ChatProblem(page.reason, actions, onRetry = chat::refreshSoon)
                else -> Transcript(chat, actions)
            }
        }
        if (page != null && page.found) {
            val pending = page.pending
            when {
                pending != null -> ApprovalBar(
                    Ask.Approval(toolLabel(pending.name), pending.target.ifEmpty { pending.detail }),
                    onApprove = { scope.launch { chat.approve(true) } },
                    onDeny = { scope.launch { chat.approve(false) } },
                )
                page.status == LiveChat.STATUS_WAITING_INPUT -> InputNeeded(page.statusMessage, actions.terminal)
            }
            LiveComposer(chat, actions)
        }
    }
}

private fun Context.findActivity(): ComponentActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is ComponentActivity) return current
        current = current.baseContext
    }
    return null
}

@Composable
private fun LiveChatHeader(chat: LiveChat, actions: ChatActions) {
    val page = chat.page
    FloatingBar {
        HeaderIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", actions.back)
        AgentAvatar(AgentKind.CLAUDE, size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            val title = page?.title?.ifEmpty { null } ?: page?.tmuxSession?.ifEmpty { null } ?: page?.herdrSession?.ifEmpty { null }
                ?: chat.target.tmuxSession ?: chat.target.herdrSession ?: "Claude Code"
            Text(title, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("chat-title"))
            val details = listOfNotNull(
                page?.project?.ifEmpty { null },
                page?.model?.ifEmpty { null }?.removePrefix("claude-"),
                page?.branch?.ifEmpty { null },
            )
            Text(
                details.joinToString(" · ").ifEmpty { "Claude Code" },
                style = MottyType.meta,
                color = MottyColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions.terminal?.let { terminal ->
            HeaderIconButton(Icons.Outlined.Terminal, "Terminal", terminal, Modifier.testTag("chat-terminal"), tint = MottyColors.text)
        }
        HeaderIconButton(Icons.Outlined.Difference, "Diff", { actions.open(Route.Code()) }, tint = MottyColors.diff)
        HeaderIconButton(Icons.Outlined.Language, "Web preview", actions.webServers, tint = MottyColors.compass)
    }
}

@Composable
private fun ChatProblem(text: String, actions: ChatActions, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, style = MottyType.rowSubtitle, color = MottyColors.text, modifier = Modifier.testTag("chat-problem"))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextAction("Try again", onRetry)
            actions.terminal?.let { TextAction("Open terminal", it, color = MottyColors.text) }
        }
    }
}

@Composable
private fun Transcript(chat: LiveChat, actions: ChatActions) {
    val items = visibleItems(chat.log.items, AppSettings.toolCalls.value)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Follow new items while the list is at the bottom; leave it where the user scrolled to.
    var stick by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }.collect { (scrolling, canScrollForward) ->
            if (scrolling) stick = !canScrollForward
        }
    }
    val lastId = items.lastOrNull()?.id
    val pending = chat.pending
    LaunchedEffect(lastId, pending.size) {
        // An index past the end lands on the last row (the working row, if shown).
        if (stick && (items.isNotEmpty() || pending.isNotEmpty())) listState.scrollToItem(items.size + pending.size + EXTRA_ROWS)
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("chat-list"), state = listState) {
            if (chat.canLoadEarlier || chat.loadingEarlier) {
                item(key = "earlier") {
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        if (chat.loadingEarlier) {
                            Spinner()
                        } else {
                            TextAction("Load earlier messages", {
                                val anchor = items.firstOrNull()?.id
                                scope.launch {
                                    chat.loadEarlier()
                                    // Stay on the message that was at the top instead of the new page's start.
                                    val index = visibleItems(chat.log.items, AppSettings.toolCalls.value).indexOfFirst { it.id == anchor }
                                    if (index >= 0) listState.scrollToItem(index + if (chat.canLoadEarlier) 1 else 0)
                                }
                            })
                        }
                    }
                }
            }
            if (items.isEmpty() && pending.isEmpty()) item(key = "empty") { MetaText("No messages yet.", Modifier.padding(16.dp)) }
            itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                val lastOfTurn = item is LiveItem.Assistant && items.getOrNull(index + 1).let { it == null || it is LiveItem.User }
                LiveItemView(item, lastOfTurn, chat.working && item is LiveItem.Tool && index >= items.lastIndex - 2, actions)
            }
            for (message in pending) {
                item(key = "pending-${message.id}") {
                    PendingBubble(message, onRetry = { chat.retry(message.id) }, onDiscard = { chat.discard(message.id) })
                }
            }
            if (chat.working) item(key = "working") { LiveWorkingRow { scope.launch { chat.keys("Escape") } } }
        }
        if (!stick && (items.isNotEmpty() || pending.isNotEmpty())) {
            RoundIconButton(
                Icons.Outlined.ArrowDownward,
                "Jump to the latest message",
                onClick = {
                    stick = true
                    scope.launch { listState.animateScrollToItem((listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                container = MottyColors.raised,
                tint = MottyColors.text,
            )
        }
    }
}

/** Rows besides the items: "Load earlier", "No messages yet" and "Working…". */
private const val EXTRA_ROWS = 3

private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** "14:05" in the phone's time zone, or empty. */
fun shortTime(rfc3339: String): String = runCatching {
    timeFormat.format(Instant.parse(rfc3339).atZone(ZoneId.systemDefault()))
}.getOrDefault("")

@Composable
private fun LiveItemView(item: LiveItem, lastOfTurn: Boolean, maybeRunning: Boolean, actions: ChatActions) {
    val padding = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    when (item) {
        is LiveItem.User -> UserBubble(item.text, item.images, padding, footer = { shortTime(item.time).takeIf { it.isNotEmpty() }?.let { MetaText(it, Modifier.padding(top = 4.dp, end = 4.dp)) } })
        is LiveItem.Assistant -> Column(padding) {
            MarkdownText(item.text, ChatBody)
            if (item.truncated) MetaText("… cut here; the full reply is in the terminal")
            if (lastOfTurn) shortTime(item.time).takeIf { it.isNotEmpty() }?.let { MetaText(it, Modifier.padding(top = 4.dp)) }
        }
        is LiveItem.Thinking -> {
            var open by remember { mutableStateOf(AppSettings.expandThinking.value) }
            Row(padding.clickable { open = !open }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Psychology, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(18.dp))
                Text(if (open) item.text else "Thinking…", style = MottyType.rowSubtitle, fontStyle = FontStyle.Italic, color = MottyColors.textSecondary)
            }
        }
        is LiveItem.Marker -> MetaText("— ${item.text} —", padding.fillMaxWidth())
        is LiveItem.Tool -> if (item.name == "TodoWrite") PlanCard(item, padding) else ToolCard(item, maybeRunning, padding, actions)
    }
}

/** What the user typed, on the right; [footer] sits under the bubble. */
@Composable
private fun UserBubble(
    text: String,
    images: Int,
    modifier: Modifier,
    dimmed: Boolean = false,
    attachments: List<Attachment> = emptyList(),
    footer: @Composable () -> Unit = {},
) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Column(Modifier.widthIn(max = 320.dp).alpha(if (dimmed) PENDING_ALPHA else 1f).clip(MottyShapes.card).background(MottyColors.high).padding(14.dp)) {
            if (attachments.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (file in attachments) AttachmentTile(file, side = 56.dp)
                }
                if (text.isNotEmpty()) Spacer(Modifier.size(8.dp))
            }
            if (images > 0) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Image, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(16.dp))
                    MetaText(if (images == 1) "1 image" else "$images images")
                }
                if (text.isNotEmpty()) Spacer(Modifier.size(6.dp))
            }
            if (text.isNotEmpty()) Text(text, style = ChatBody, color = MottyColors.text)
        }
        footer()
    }
}

/** A prompt sent from here that the transcript has not shown yet: greyed like Claude Code's queued input. */
@Composable
private fun PendingBubble(message: PendingMessage, onRetry: () -> Unit, onDiscard: () -> Unit) {
    val padding = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    UserBubble(message.text, images = 0, modifier = padding.testTag("pending-message"), dimmed = message.state != PendingState.FAILED, attachments = message.attachments) {
        Row(Modifier.padding(top = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (message.state) {
                PendingState.SENDING -> MetaText(Attachments.describe(message.upload), Modifier.testTag("pending-status"))
                PendingState.SENT -> MetaText("Sent, waiting for Claude")
                PendingState.FAILED -> {
                    Text(
                        message.error?.let { "Not sent: $it" } ?: "Not sent",
                        style = MottyType.meta,
                        color = MottyColors.destructive,
                        modifier = Modifier.weight(1f, fill = false).testTag("pending-error"),
                    )
                    TextAction("Retry", onRetry, modifier = Modifier.testTag("pending-retry"))
                    TextAction("Discard", onDiscard)
                }
            }
        }
    }
}

private const val PENDING_ALPHA = 0.5f

/** Claude Code's names, as its terminal shows them. */
fun toolLabel(name: String): String = when {
    name == "Edit" || name == "MultiEdit" -> "Update"
    name == "Agent" -> "Task"
    // mcp__server__tool
    name.startsWith("mcp__") -> name.removePrefix("mcp__").split("__").joinToString(" · ")
    else -> name
}

private fun toolIcon(name: String): ImageVector = when (name) {
    "Bash" -> Icons.Outlined.Terminal
    "Read", "NotebookRead" -> Icons.Outlined.Description
    "Edit", "MultiEdit", "Write", "NotebookEdit" -> Icons.Outlined.Edit
    "Grep", "Glob" -> Icons.Outlined.Search
    "WebFetch", "WebSearch" -> Icons.Outlined.Language
    "Task", "Agent" -> Icons.Outlined.SmartToy
    "Skill" -> Icons.Outlined.AutoAwesome
    else -> Icons.Outlined.Extension
}

/** Lines of an edit shown before the card is opened. */
private const val SMALL_DIFF_LINES = 8

@Composable
private fun ToolCard(item: LiveItem.Tool, maybeRunning: Boolean, modifier: Modifier, actions: ChatActions) {
    var open by rememberSaveable(item.id) { mutableStateOf(false) }
    val result = item.result
    val diff = result?.diff?.ifEmpty { null } ?: item.inputDiff
    val isEdit = item.name in setOf("Edit", "MultiEdit", "Write")
    val output = result?.output.orEmpty()
    val canOpen = output.isNotEmpty() || item.inputText.isNotEmpty() || diff.size > SMALL_DIFF_LINES || (!isEdit && diff.isNotEmpty()) || item.detail.isNotEmpty()
    BlockSurface(modifier.testTag("tool-card").clickable(enabled = canOpen) { open = !open }) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(toolIcon(item.name), contentDescription = null, modifier = Modifier.size(16.dp), tint = MottyColors.accent)
                Text(toolLabel(item.name), style = MottyType.meta, color = MottyColors.text)
                Text(
                    item.target,
                    style = MottyType.meta,
                    color = MottyColors.textSecondary,
                    maxLines = if (open) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                ToolStatus(result, diff, isEdit, maybeRunning)
            }
            if (isEdit && diff.isNotEmpty()) {
                DiffLines(if (open) diff else diff.take(SMALL_DIFF_LINES), Modifier.padding(top = 8.dp))
                if (!open && diff.size > SMALL_DIFF_LINES) MetaText("${diff.size - SMALL_DIFF_LINES} more lines", Modifier.padding(top = 4.dp))
            }
            if (open) {
                if (item.detail.isNotEmpty()) MetaText(item.detail, Modifier.padding(top = 6.dp))
                if (item.inputText.isNotEmpty()) CodeBlock(item.inputText, Modifier.padding(top = 8.dp))
                if (!isEdit && diff.isNotEmpty()) DiffLines(diff, Modifier.padding(top = 8.dp))
                if (output.isNotEmpty()) {
                    Text(
                        output,
                        style = MottyType.meta,
                        color = if (result?.isError == true) MottyColors.destructive else CodeColors.code,
                        modifier = Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                        softWrap = false,
                    )
                }
                if (result?.truncated == true) MetaText("Cut here; the rest is in the terminal.", Modifier.padding(top = 4.dp))
                if (item.name == "Read" && item.target.isNotEmpty()) {
                    TextAction("Open file", { actions.open(Route.FileSource(item.target)) }, Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun ToolStatus(result: ToolResult?, diff: List<String>, isEdit: Boolean, maybeRunning: Boolean) {
    if (result == null) {
        if (maybeRunning) Spinner()
        return
    }
    when {
        result.isError -> {
            MetaText(result.summary.ifEmpty { "Error" }, color = MottyColors.destructive)
            Icon(Icons.Filled.Close, contentDescription = "Failed", modifier = Modifier.size(16.dp), tint = MottyColors.destructive)
        }
        else -> {
            val summary = result.summary.ifEmpty {
                if (isEdit) "+${diff.count { it.startsWith("+") }} −${diff.count { it.startsWith("-") }}" else ""
            }
            if (summary.isNotEmpty()) MetaText(summary, color = MottyColors.ok)
            Icon(Icons.Filled.Check, contentDescription = "Succeeded", modifier = Modifier.size(16.dp), tint = MottyColors.ok)
        }
    }
}

/** A few lines of a diff with the usual colours. */
@Composable
private fun DiffLines(lines: List<String>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().clip(MottyShapes.small).horizontalScroll(rememberScrollState())) {
        for (line in lines) {
            val (background, color) = when {
                line.startsWith("+") -> CodeColors.addedLine to CodeColors.added
                line.startsWith("-") -> CodeColors.removedLine to CodeColors.removed
                else -> Color.Transparent to CodeColors.code
            }
            Text(
                line.ifEmpty { " " },
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = color,
                softWrap = false,
                modifier = Modifier.background(background).padding(horizontal = 6.dp),
            )
        }
    }
}

/** TodoWrite as the plan checklist. */
@Composable
private fun PlanCard(item: LiveItem.Tool, modifier: Modifier) {
    BlockSurface(modifier) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (todo in item.todos) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val icon = when {
                        todo.done -> Icons.Filled.CheckBox
                        todo.status == "in_progress" -> Icons.Filled.IndeterminateCheckBox
                        else -> Icons.Filled.CheckBoxOutlineBlank
                    }
                    Icon(icon, contentDescription = todo.status, tint = MottyColors.accent)
                    Text(
                        todo.text,
                        style = MottyType.rowSubtitle,
                        textDecoration = if (todo.done) TextDecoration.LineThrough else null,
                        color = if (todo.done) MottyColors.textSecondary else MottyColors.text,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveWorkingRow(onStop: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AgentStateIndicator(AgentState.WORKING)
        Spacer(Modifier.width(8.dp))
        Text("Working…", style = MottyType.rowSubtitle, color = MottyColors.textSecondary, modifier = Modifier.weight(1f))
        TextAction("Stop", onStop, color = MottyColors.destructive)
    }
}

/** Claude asks something Chat View cannot answer yet (a question dialog): the terminal can. */
@Composable
private fun InputNeeded(message: String, terminal: (() -> Unit)?) {
    BlockSurface(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MottyColors.raised) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Claude Code is asking you", style = MottyType.rowTitle, color = MottyColors.attention)
                if (message.isNotEmpty()) Text(message, style = MottyType.meta, color = MottyColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (terminal != null) SecondaryButton("Answer", terminal)
        }
    }
}

/**
 * Types into the agent's pane: the text and Enter, plus Claude Code's quick keys (Esc interrupts,
 * Shift+Tab cycles the permission mode, / starts a command). `>_` goes back to the terminal.
 * The text field grows to [COMPOSER_MAX_LINES] and then scrolls; it also gives way to the quick
 * keys and the button row, which are measured first, so Send stays on screen above the keyboard.
 */
@Composable
internal fun LiveComposer(chat: LiveChat, actions: ChatActions) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable(chat.target) { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val mode = chat.page?.permissionMode.orEmpty()
    // The prompt leaves the field at once and waits greyed in the chat until the transcript has it.
    fun send() {
        val message = text
        val files = chat.draft
        if (message.isBlank() && files.isEmpty()) return
        chat.submit(message, files)
        chat.draft = emptyList()
        text = ""
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris -> chat.attach(uris, "image/*") }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> chat.attach(uris) }
    var cameraTarget by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        cameraTarget?.takeIf { taken }?.let { chat.attach(listOf(it), "image/jpeg") }
        cameraTarget = null
    }
    fun takePhoto() {
        val target = AttachmentSource.newCameraTarget(context)
        cameraTarget = target
        camera.launch(target)
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) takePhoto() else chat.notice = "Allow the camera in Android's settings to take a photo here."
    }
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    // The transcript goes after what is typed; Auto send sends the message right away.
    val dictation = rememberDictation("chat") { heard ->
        text = if (text.isBlank()) heard else text.trimEnd() + " " + heard
        if (AppSettings.voiceAutoSend.value) send()
    }
    DictationPrompts(dictation)
    BlockSurface(Modifier.padding(8.dp), color = MottyColors.raised) {
        if (dictation.active) DictationBar(dictation, container = MottyColors.card)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PillChip("Esc", selected = false, onClick = { scope.launch { chat.keys("Escape") } })
            PillChip(if (mode.isEmpty()) "⇧Tab mode" else "⇧Tab · ${modeLabel(mode)}", selected = false, onClick = { scope.launch { chat.keys("BTab") } })
            PillChip("/", selected = false, onClick = { if (!text.startsWith("/")) text = "/$text" })
        }
        if (chat.draft.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 8.dp).testTag("chat-attachments"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (file in chat.draft) AttachmentTile(file, onRemove = { chat.removeFromDraft(file.uri) })
            }
        }
        FilledField(
            value = text,
            onValueChange = { text = it },
            placeholder = "Message Claude Code…",
            singleLine = false,
            maxLines = COMPOSER_MAX_LINES,
            container = MottyColors.raised,
            modifier = Modifier.weight(1f, fill = false).testTag("chat-composer"),
        )
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                HeaderIconButton(Icons.Outlined.Add, "Attach", { menu = true }, modifier = Modifier.testTag("chat-attach"))
                PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    PopoverItem("Photos", {
                        menu = false
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }, Icons.Outlined.Image)
                    if (hasCamera) {
                        PopoverItem("Camera", {
                            menu = false
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                                takePhoto()
                            } else {
                                cameraPermission.launch(Manifest.permission.CAMERA)
                            }
                        }, Icons.Outlined.CameraAlt)
                    }
                    PopoverItem("File", {
                        menu = false
                        filePicker.launch(arrayOf("*/*"))
                    }, Icons.Outlined.Description)
                }
            }
            val terminal = actions.terminal
            if (terminal != null) TextAction(">_", terminal, color = MottyColors.text)
            Spacer(Modifier.weight(1f))
            HeaderIconButton(Icons.Outlined.Mic, "Dictate", { dictation.start() }, modifier = Modifier.testTag("chat-dictate"), tint = MottyColors.textSecondary)
            HeaderIconButton(
                Icons.AutoMirrored.Outlined.Send,
                "Send",
                ::send,
                modifier = Modifier.testTag("chat-send"),
                tint = if (text.isNotBlank() || chat.draft.isNotEmpty()) MottyColors.accent else MottyColors.textTertiary,
            )
        }
    }
}

private const val COMPOSER_MAX_LINES = 6

private fun modeLabel(mode: String): String = when (mode) {
    "default" -> "ask"
    "acceptEdits" -> "accept edits"
    "bypassPermissions" -> "bypass"
    else -> mode
}
