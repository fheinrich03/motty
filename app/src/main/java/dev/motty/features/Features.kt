package dev.motty.features

import dev.motty.features.agents.AgentSource
import dev.motty.features.agents.FakeAgentSource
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
    var usage: UsageSource = FakeUsageSource()
    var webServers: WebServerSource = FakeWebServerSource()
}
