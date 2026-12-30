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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Commit
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.chat.ChatItem
import dev.motty.nav.Route
import dev.motty.ui.common.PreviewTag
import dev.motty.ui.common.previewToast
import dev.motty.ui.theme.StatusColors

/** What Chat View can open around it. */
class ChatActions(
    val back: () -> Unit,
    val open: (Route) -> Unit,
    val webServers: () -> Unit,
    /** Back to the live terminal, or null when no session is open. */
    val terminal: (() -> Unit)?,
)

/**
 * Chat View: the agent's conversation as messages, tool cards and plans, with the approval bar
 * and a composer, instead of the raw terminal.
 */
@Composable
fun ChatScreen(route: Route.Chat, actions: ChatActions) {
    val agent = Features.agents.agent(route.agentId)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding().imePadding()) {
        if (agent == null) {
            IconButton(onClick = actions.back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Couldn't load this chat: the agent isn't running anymore.", modifier = Modifier.padding(24.dp))
            return@Column
        }
        ChatHeader(agent, actions)
        val items = Features.chat.transcript(agent)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = false) {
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
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions.back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            AgentAvatar(agent.kind)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(agent.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    PreviewTag()
                }
                Text(
                    "${agent.project} · ${agent.model} · ${agent.branch} · ${agent.context}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { actions.open(Route.Code()) }) { Icon(Icons.Filled.AccountTree, contentDescription = "Diff") }
            IconButton(onClick = actions.webServers) { Icon(Icons.Filled.Language, contentDescription = "Web preview") }
        }
    }
}

@Composable
private fun ChatItemView(item: ChatItem, actions: ChatActions) {
    val padding = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    when (item) {
        is ChatItem.User -> Box(padding.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.widthIn(max = 320.dp)) {
                Column(Modifier.padding(14.dp)) {
                    if (item.withImage) {
                        Box(
                            Modifier.fillMaxWidth().height(120.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.medium),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.Image, contentDescription = "Attached screenshot") }
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(item.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        is ChatItem.Assistant -> Text(item.text, style = MaterialTheme.typography.bodyLarge, modifier = padding)
        is ChatItem.Thinking -> {
            var open by remember { mutableStateOf(false) }
            Row(padding.clickable { open = !open }, verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Text(
                    if (open) item.text else "Thinking…",
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        is ChatItem.Plan -> Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = padding.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((step, done) in item.steps) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (done) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(step, textDecoration = if (done) TextDecoration.LineThrough else null, color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
                    }
                }
            }
        }
        is ChatItem.Tool -> {
            var open by remember { mutableStateOf(false) }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.large,
                modifier = padding.fillMaxWidth().clickable {
                    if (item.name == "Update") actions.open(Route.DiffFile(item.target)) else open = !open
                },
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(item.name, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                        Text(item.target, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(item.summary, style = MaterialTheme.typography.labelSmall, color = StatusColors.ok)
                        if (item.ok) Icon(Icons.Filled.Check, contentDescription = "Succeeded", modifier = Modifier.size(16.dp), tint = StatusColors.ok)
                    }
                    if (open) {
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Text(item.output, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        is ChatItem.Marker -> Text(
            "— ${item.text} —",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = padding.fillMaxWidth(),
        )
    }
}

@Composable
private fun WorkingRow() {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AgentStateIndicator(AgentState.WORKING)
        Spacer(Modifier.width(8.dp))
        Text("Working…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = { previewToast(context, "interrupt the agent (Esc)") }) { Text("Stop") }
    }
}

/** Floating bar over the composer while the agent waits for approval. */
@Composable
fun ApprovalBar(ask: Ask.Approval, onApprove: () -> Unit, onDeny: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Waiting for approval", style = MaterialTheme.typography.titleSmall)
                Text("${ask.action} · ${ask.command}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onDeny) { Text("Deny") }
            Button(onClick = onApprove) { Text("Approve") }
        }
    }
}

@Composable
private fun QuestionCard(ask: Ask.Question, onAnswer: (String) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(ask.question, style = MaterialTheme.typography.titleSmall)
            for (option in ask.options) {
                OutlinedButton(onClick = { onAnswer(option) }, modifier = Modifier.fillMaxWidth()) { Text(option) }
            }
            Text("Or type your own answer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Text, voice and attachments, sent as one message. `>_` goes back to the terminal. */
@Composable
fun Composer(placeholder: String, onSend: (String) -> Unit, actions: ChatActions?) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    ) {
        Column {
            TextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(placeholder) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.Add, contentDescription = "Attach") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        MenuEntry("Skills", Icons.Filled.AutoAwesome) { menu = false; previewToast(context, "insert a skill") }
                        MenuEntry("Favorites", Icons.Filled.Star) { menu = false; previewToast(context, "insert a saved prompt") }
                        MenuEntry("History", Icons.Filled.History) { menu = false; previewToast(context, "pick an earlier prompt") }
                        MenuEntry("Changes", Icons.Filled.AccountTree) { menu = false; actions?.open?.invoke(Route.Code(dev.motty.nav.CodeTab.CHANGES)) }
                        MenuEntry("Files", Icons.Filled.Folder) { menu = false; actions?.open?.invoke(Route.Code(dev.motty.nav.CodeTab.BROWSE)) }
                        MenuEntry("Commits", Icons.Filled.Commit) { menu = false; actions?.open?.invoke(Route.Code(dev.motty.nav.CodeTab.HISTORY)) }
                        MenuEntry("Preview", Icons.Filled.Language) { menu = false; actions?.webServers?.invoke() }
                        MenuEntry("New agent", Icons.Filled.SmartToy) { menu = false; previewToast(context, "start another agent in a new pane") }
                        HorizontalDivider()
                        MenuEntry("Camera", Icons.Filled.CameraAlt) { menu = false; previewToast(context, "attach a photo") }
                        MenuEntry("Photos", Icons.Filled.Image) { menu = false; previewToast(context, "attach an image") }
                        MenuEntry("File", Icons.Filled.Description) { menu = false; previewToast(context, "upload a file to the host") }
                        MenuEntry("Paste image", Icons.Filled.ContentPaste) { menu = false; previewToast(context, "paste the image from the clipboard") }
                    }
                }
                actions?.terminal?.let { terminal ->
                    TextButton(onClick = terminal) { Text(">_", fontFamily = FontFamily.Monospace) }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { previewToast(context, "dictate into the composer") }) { Icon(Icons.Filled.Mic, contentDescription = "Dictate") }
                IconButton(
                    onClick = {
                        onSend(text)
                        text = ""
                    },
                    enabled = text.isNotBlank(),
                ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send") }
            }
        }
    }
}

@Composable
private fun MenuEntry(label: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, contentDescription = null) }, onClick = onClick)
}

/** Close button used by full-screen panels. */
@Composable
fun CloseButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(Icons.Filled.Close, contentDescription = "Close") }
}
