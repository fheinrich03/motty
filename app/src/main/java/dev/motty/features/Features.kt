package dev.motty.features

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
}
