package dev.motty.features

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.motty.agents.HostAgents
import dev.motty.agents.LiveAgentSource
import dev.motty.features.agents.AgentSource
import dev.motty.features.agents.FakeAgentSource
import dev.motty.features.chat.ChatSource
import dev.motty.features.chat.FakeChatSource
import dev.motty.features.code.CodeSource
import dev.motty.features.code.FakeCodeSource
import dev.motty.features.picker.FakePickerSource
import dev.motty.features.picker.PickerSource
import dev.motty.features.preview.FakeWebServerSource
import dev.motty.features.preview.WebServerSource
import dev.motty.features.usage.FakeUsageSource
import dev.motty.features.usage.UsageSource

/**
 * The data behind the preview screens, one small interface per feature. Each starts as an
 * in-memory fake; swapping in a real implementation here wires the screens to the hosts.
 */
object Features {
    var agents: AgentSource = FakeAgentSource()
    var chat: ChatSource = FakeChatSource(agents)
    var usage: UsageSource = FakeUsageSource()
    var webServers: WebServerSource = FakeWebServerSource()
    var code: CodeSource = FakeCodeSource()
    var picker: PickerSource = FakePickerSource()

    /** Replaces the real inbox, e.g. with [agents] so UI tests see the samples. Compose state. */
    var inboxOverride by mutableStateOf<AgentSource?>(null)

    /** The real agents on the saved hosts, from motty-host: Inbox, agent details and the badge. */
    fun inbox(context: Context): AgentSource = inboxOverride ?: LiveAgentSource.get(context)

    /** The source an agent comes from: the real inbox, or the samples behind the previews. */
    fun sourceOf(agentId: String, context: Context): AgentSource = if (HostAgents.isLive(agentId)) inbox(context) else agents
}
