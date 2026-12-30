package dev.motty.features.picker

import dev.motty.features.agents.AgentKind

/** A herdr workspace offered in the session picker. */
data class HerdrWorkspace(val name: String, val session: String, val focused: Boolean)

/** A project folder an agent worked in lately, offered under Recent. */
data class RecentDir(val name: String, val parent: String, val ago: String, val agent: AgentKind)

/** What the session picker offers besides tmux, which motty already reads from the host. */
interface PickerSource {
    fun herdr(host: String): List<HerdrWorkspace>

    fun recent(host: String): List<RecentDir>
}

class FakePickerSource : PickerSource {
    override fun herdr(host: String) = listOf(
        HerdrWorkspace("motty", "main", focused = true),
        HerdrWorkspace("kanzlei", "main", focused = false),
        HerdrWorkspace("homelab", "ops", focused = false),
    )

    override fun recent(host: String) = listOf(
        RecentDir("motty", "~/code", "5m ago", AgentKind.CLAUDE),
        RecentDir("notes-sync", "~/code", "1h ago", AgentKind.OPENCODE),
        RecentDir("kanzlei", "~/work", "yesterday", AgentKind.CODEX),
        RecentDir("dotfiles", "~", "3d ago", AgentKind.CLAUDE),
    )
}
