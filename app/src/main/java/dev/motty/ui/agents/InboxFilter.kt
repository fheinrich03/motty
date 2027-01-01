package dev.motty.ui.agents

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.ui.design.PillChip

/** Whether an agent started a task on its own (main) or works in a worker's workspace (sub). */
enum class AgentLevel(val label: String) { MAIN("Main agent"), SUB("Subagent") }

/** Which agents the inbox lists: by kind (Claude Code, Codex, ...) and level; both together narrow it down. */
data class InboxFilter(val kind: AgentKind? = null, val level: AgentLevel? = null) {
    val active: Boolean get() = kind != null || level != null

    fun allows(agent: Agent, isSubagent: Boolean): Boolean =
        (kind == null || agent.kind == kind) && (level == null || (level == AgentLevel.SUB) == isSubagent)

    companion object {
        val Saver: Saver<InboxFilter, Any> = listSaver<InboxFilter, String>(
            save = { filter -> listOf(filter.kind?.name.orEmpty(), filter.level?.name.orEmpty()) },
            restore = { saved ->
                InboxFilter(
                    AgentKind.entries.firstOrNull { it.name == saved[0] },
                    AgentLevel.entries.firstOrNull { it.name == saved[1] },
                )
            },
        )
    }
}

/** One chip per agent kind, then one per level; a second tap on a chip clears it. Put it in a row. */
@Composable
fun InboxFilterChips(filter: InboxFilter, onFilter: (InboxFilter) -> Unit) {
    for (kind in AgentKind.entries) {
        PillChip(
            kind.label,
            selected = filter.kind == kind,
            onClick = { onFilter(filter.copy(kind = if (filter.kind == kind) null else kind)) },
            modifier = Modifier.testTag("inbox-filter-kind-${kind.name}"),
        )
    }
    for (level in AgentLevel.entries) {
        PillChip(
            level.label,
            selected = filter.level == level,
            onClick = { onFilter(filter.copy(level = if (filter.level == level) null else level)) },
            modifier = Modifier.testTag("inbox-filter-level-${level.name}"),
        )
    }
}
