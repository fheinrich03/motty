package dev.motty.ui.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Commit
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Difference
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.chat.ChatItem
import dev.motty.nav.CodeTab
import dev.motty.nav.Route
import dev.motty.ui.design.BlockSurface
import dev.motty.ui.design.CompactButton
import dev.motty.ui.design.FilledField
import dev.motty.ui.design.FloatingBar
import dev.motty.ui.design.HeaderIconButton
import dev.motty.ui.design.Icon
import dev.motty.ui.design.MetaText
import dev.motty.ui.design.MottyColors
import dev.motty.ui.design.MottyShapes
import dev.motty.ui.design.MottyType
import dev.motty.ui.design.PopoverGap
import dev.motty.ui.design.PopoverItem
import dev.motty.ui.design.PopoverMenu
import dev.motty.ui.design.PreviewMarker
import dev.motty.ui.design.RowDivider
import dev.motty.ui.design.SecondaryButton
import dev.motty.ui.design.Text
import dev.motty.ui.design.TextAction
import dev.motty.ui.design.previewToast

/** What Chat View can open around it. */
class ChatActions(
    val back: () -> Unit,
    val open: (Route) -> Unit,
    val webServers: () -> Unit,
    /** Back to the live terminal, or null when no session is open. */
    val terminal: (() -> Unit)?,
    /** Opens the session sidebar from the top bar's overflow menu; null hides the entry. */
    val sessions: (() -> Unit)? = null,
    /** Opens the History sheet from the overflow menu; null hides the entry. */
    val history: (() -> Unit)? = null,
)

/**
 * Chat View: the agent's conversation as messages, tool cards and plans, with the approval bar
 * and a composer, instead of the raw terminal.
 */
@Composable
fun ChatScreen(route: Route.Chat, actions: ChatActions) {
    val agent = Features.agents.agent(route.agentId)
    Column(Modifier.fillMaxSize().background(MottyColors.background).safeDrawingPadding().imePadding()) {
        if (agent == null) {
            HeaderIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", actions.back)
            Text("Couldn't load this chat: the agent isn't running anymore.", color = MottyColors.text, modifier = Modifier.padding(24.dp))
            return@Column
        }
        ChatHeader(agent, actions)
        val items = Features.chat.transcript(agent)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(items) { _, item -> ChatItemView(item, actions) }
            if (agent.state == AgentState.WORKING) item { WorkingRow() }
        }
        when (val ask = agent.ask) {
            is Ask.Approval -> ApprovalBar(ask, onApprove = { Features.agents.approve(agent.id) }, onDeny = { Features.agents.deny(agent.id) })
            is Ask.Question -> QuestionCard(ask) { Features.agents.answer(agent.id, it) }
            null -> Unit
        }
        Composer(
            placeholder = "Message ${agent.kind.label}…",
            onSend = { Features.chat.send(agent, it) },
            actions = actions,
        )
    }
}

@Composable
private fun ChatHeader(agent: Agent, actions: ChatActions) {
    FloatingBar {
        HeaderIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", actions.back)
        AgentAvatar(agent.kind, size = 28.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(agent.title, style = MottyType.rowTitle, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                PreviewMarker()
            }
            Text(
                "${agent.project} · ${agent.model} · ${agent.branch} · ${agent.context}%",
                style = MottyType.meta,
                color = MottyColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HeaderIconButton(Icons.Outlined.Difference, "Diff", { actions.open(Route.Code()) }, tint = MottyColors.diff)
        HeaderIconButton(Icons.Outlined.Language, "Web preview", actions.webServers, tint = MottyColors.compass)
    }
}

@Composable
private fun ChatItemView(item: ChatItem, actions: ChatActions) {
    val padding = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    when (item) {
        is ChatItem.User -> Box(padding.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Column(Modifier.widthIn(max = 320.dp).clip(MottyShapes.card).background(MottyColors.high).padding(14.dp)) {
                if (item.withImage) {
                    Box(
                        Modifier.fillMaxWidth().height(120.dp).clip(MottyShapes.small).background(MottyColors.raised),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Image, contentDescription = "Attached screenshot", tint = MottyColors.textSecondary) }
                    Spacer(Modifier.height(8.dp))
                }
                Text(item.text, style = MottyType.rowTitle, color = MottyColors.text)
            }
        }
        is ChatItem.Assistant -> Text(item.text, style = MottyType.rowTitle, color = MottyColors.text, modifier = padding)
        is ChatItem.Thinking -> {
            var open by remember { mutableStateOf(false) }
            Row(padding.clickable { open = !open }, verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Psychology, contentDescription = null, tint = MottyColors.textSecondary, modifier = Modifier.size(18.dp))
                Text(
                    if (open) item.text else "Thinking…",
                    style = MottyType.rowSubtitle,
                    fontStyle = FontStyle.Italic,
                    color = MottyColors.textSecondary,
                )
            }
        }
        is ChatItem.Plan -> BlockSurface(padding) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((step, done) in item.steps) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (done) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank, contentDescription = null, tint = MottyColors.accent)
                        Text(
                            step,
                            style = MottyType.rowSubtitle,
                            textDecoration = if (done) TextDecoration.LineThrough else null,
                            color = if (done) MottyColors.textSecondary else MottyColors.text,
                        )
                    }
                }
            }
        }
        is ChatItem.Tool -> {
            var open by remember { mutableStateOf(false) }
            BlockSurface(
                padding.clickable {
                    if (item.name == "Update") actions.open(Route.DiffFile(item.target)) else open = !open
                },
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Terminal, contentDescription = null, modifier = Modifier.size(16.dp), tint = MottyColors.accent)
                        Text(item.name, style = MottyType.meta, color = MottyColors.text)
                        Text(item.target, style = MottyType.meta, color = MottyColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        MetaText(item.summary, color = MottyColors.ok)
                        if (item.ok) Icon(Icons.Filled.Check, contentDescription = "Succeeded", modifier = Modifier.size(16.dp), tint = MottyColors.ok)
                    }
                    if (open) {
                        RowDivider(Modifier.padding(vertical = 8.dp), inset = 0.dp)
                        Text(item.output, style = MottyType.meta, color = MottyColors.text)
                    }
                }
            }
        }
        is ChatItem.Marker -> MetaText("— ${item.text} —", padding.fillMaxWidth())
    }
}

@Composable
private fun WorkingRow() {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AgentStateIndicator(AgentState.WORKING)
        Spacer(Modifier.width(8.dp))
        Text("Working…", style = MottyType.rowSubtitle, color = MottyColors.textSecondary, modifier = Modifier.weight(1f))
        TextAction("Stop", { previewToast(context, "interrupt the agent (Esc)") }, color = MottyColors.destructive)
    }
}

/** Floating bar over the composer while the agent waits for approval. */
@Composable
fun ApprovalBar(ask: Ask.Approval, onApprove: () -> Unit, onDeny: () -> Unit) {
    BlockSurface(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MottyColors.raised) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Waiting for approval", style = MottyType.rowTitle, color = MottyColors.attention)
                Text("${ask.action} · ${ask.command}", style = MottyType.meta, color = MottyColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextAction("Deny", onDeny, color = MottyColors.destructive)
            CompactButton("Approve", onApprove)
        }
    }
}

@Composable
private fun QuestionCard(ask: Ask.Question, onAnswer: (String) -> Unit) {
    BlockSurface(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MottyColors.raised) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(ask.question, style = MottyType.rowTitle, color = MottyColors.text)
            for (option in ask.options) SecondaryButton(option, { onAnswer(option) }, Modifier.fillMaxWidth())
            MetaText("Or type your own answer")
        }
    }
}

/** Text, voice and attachments, sent as one message. `>_` goes back to the terminal. */
@Composable
fun Composer(placeholder: String, onSend: (String) -> Unit, actions: ChatActions?) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    fun pick(action: () -> Unit) {
        menu = false
        action()
    }
    BlockSurface(Modifier.padding(8.dp), color = MottyColors.raised) {
        FilledField(
            value = text,
            onValueChange = { text = it },
            placeholder = placeholder,
            singleLine = false,
            container = MottyColors.raised,
        )
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                HeaderIconButton(Icons.Outlined.Add, "Attach", { menu = true })
                PopoverMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    PopoverItem("Skills", { pick { previewToast(context, "insert a skill") } }, Icons.Outlined.AutoAwesome)
                    PopoverItem("Favorites", { pick { previewToast(context, "insert a saved prompt") } }, Icons.Outlined.StarOutline)
                    PopoverItem("History", { pick { previewToast(context, "pick an earlier prompt") } }, Icons.Outlined.History)
                    PopoverItem("Changes", { pick { actions?.open?.invoke(Route.Code(CodeTab.CHANGES)) } }, Icons.Outlined.Difference)
                    PopoverItem("Files", { pick { actions?.open?.invoke(Route.Code(CodeTab.BROWSE)) } }, Icons.Outlined.Folder)
                    PopoverItem("Commits", { pick { actions?.open?.invoke(Route.Code(CodeTab.HISTORY)) } }, Icons.Outlined.Commit)
                    PopoverItem("Preview", { pick { actions?.webServers?.invoke() } }, Icons.Outlined.Language)
                    PopoverItem("New agent", { pick { previewToast(context, "start another agent in a new pane") } }, Icons.Outlined.SmartToy)
                    PopoverGap()
                    PopoverItem("Camera", { pick { previewToast(context, "attach a photo") } }, Icons.Outlined.CameraAlt)
                    PopoverItem("Photos", { pick { previewToast(context, "attach an image") } }, Icons.Outlined.Image)
                    PopoverItem("File", { pick { previewToast(context, "upload a file to the host") } }, Icons.Outlined.Description)
                    PopoverItem("Paste image", { pick { previewToast(context, "paste the image from the clipboard") } }, Icons.Outlined.ContentPaste)
                }
            }
            val terminal = actions?.terminal
            if (terminal != null) TextAction(">_", terminal, color = MottyColors.text)
            Spacer(Modifier.weight(1f))
            HeaderIconButton(Icons.Outlined.Mic, "Dictate", { previewToast(context, "dictate into the composer") }, tint = MottyColors.textSecondary)
            HeaderIconButton(
                Icons.AutoMirrored.Outlined.Send,
                "Send",
                {
                    if (text.isNotBlank()) {
                        onSend(text)
                        text = ""
                    }
                },
                tint = if (text.isNotBlank()) MottyColors.accent else MottyColors.textTertiary,
            )
        }
    }
}

/** Close button used by full-screen panels. */
@Composable
fun CloseButton(onClick: () -> Unit) {
    HeaderIconButton(Icons.Filled.Close, "Close", onClick)
}
