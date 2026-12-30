package dev.motty.ui.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.motty.features.Features
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.features.agents.ago
import dev.motty.nav.Route
import dev.motty.ui.common.MottyScaffold
import dev.motty.ui.common.StatusDot
import dev.motty.ui.common.previewToast

/** An agent from the inbox: state, what it asks, its last reply and a reply box. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentDetailScreen(route: Route.AgentDetail, onOpen: (Route) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val source = Features.agents
    val agent = source.agent(route.agentId)
    MottyScaffold(route, onBack = onBack, title = agent?.title ?: "Agent") { padding ->
        if (agent == null) {
            Text("This agent isn't running anymore.", modifier = Modifier.padding(padding).padding(24.dp))
            return@MottyScaffold
        }
        var reply by rememberSaveable { mutableStateOf("") }
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AgentAvatar(agent.kind, size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(agent.kind.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${agent.host} · ${agent.project} · ${agent.branch} · ${agent.model}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(progress = { agent.context / 100f }, strokeWidth = 3.dp)
                    Text("${agent.context}%", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusDot(agent.state.color())
                Text("${agent.state.label} · ${ago(agent.minutesAgo)}", style = MaterialTheme.typography.labelLarge)
            }
            Text(agent.detail, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))

            when (val ask = agent.ask) {
                is Ask.Approval -> Card("Wants approval") {
                    Text(ask.action, style = MaterialTheme.typography.labelMedium)
                    Text(ask.command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { source.deny(agent.id) }, modifier = Modifier.weight(1f)) { Text("Deny") }
                        Button(onClick = { source.approve(agent.id) }, modifier = Modifier.weight(1f)) { Text("Allow") }
                    }
                }
                is Ask.Question -> Card("Question") {
                    Text(ask.question, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (option in ask.options) OutlinedButton(onClick = { source.answer(agent.id, option) }) { Text(option) }
                    }
                    Text("Or type your own answer below.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                null -> Unit
            }

            Card("Last reply", trailing = {
                IconButton(onClick = { previewToast(context, "read the reply aloud") }) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Read aloud")
                }
            }) {
                Text(agent.lastReply, style = MaterialTheme.typography.bodyLarge)
            }

            OutlinedTextField(
                value = reply,
                onValueChange = { reply = it },
                placeholder = { Text(if (agent.state == AgentState.NEEDS_YOU) "Answer…" else "Reply without opening the terminal") },
                trailingIcon = {
                    Row {
                        IconButton(onClick = { previewToast(context, "dictate a reply") }) { Icon(Icons.Filled.Mic, contentDescription = "Dictate") }
                        IconButton(
                            onClick = {
                                if (agent.ask is Ask.Question) source.answer(agent.id, reply) else source.reply(agent.id, reply)
                                reply = ""
                            },
                            enabled = reply.isNotBlank(),
                        ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send") }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            )

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onOpen(Route.Chat(agent.id)) }) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Open Chat View")
                }
                OutlinedButton(onClick = { onOpen(Route.Code()) }) {
                    Icon(Icons.Filled.AccountTree, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Diff")
                }
            }
            OutlinedButton(onClick = { previewToast(context, "attach the agent's tmux pane in the terminal") }, modifier = Modifier.padding(top = 8.dp)) {
                Icon(Icons.Filled.Terminal, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open in terminal")
            }
        }
    }
}

@Composable
private fun Card(title: String, trailing: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                trailing()
            }
            content()
        }
    }
}
