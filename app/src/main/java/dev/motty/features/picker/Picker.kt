package dev.motty.features.picker

import dev.motty.features.agents.AgentKind

/** A project folder an agent worked in lately, offered under Recent. */
data class RecentDir(val name: String, val parent: String, val ago: String, val agent: AgentKind)

/** What the session picker offers besides tmux and herdr, which motty reads from the host. */
interface PickerSource {
    fun recent(host: String): List<RecentDir>
}

class FakePickerSource : PickerSource {
    override fun recent(host: String) = listOf(
        RecentDir("motty", "~/code", "5m ago", AgentKind.CLAUDE),
        RecentDir("notes-sync", "~/code", "1h ago", AgentKind.OPENCODE),
        RecentDir("kanzlei", "~/work", "yesterday", AgentKind.CODEX),
        RecentDir("dotfiles", "~", "3d ago", AgentKind.CLAUDE),
    )
}
