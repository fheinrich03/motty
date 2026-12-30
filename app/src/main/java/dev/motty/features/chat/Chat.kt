package dev.motty.features.chat

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentSource

/** One entry of an agent's conversation as Chat View shows it. */
sealed interface ChatItem {
    data class User(val text: String, val withImage: Boolean = false) : ChatItem

    data class Assistant(val text: String) : ChatItem

    data class Thinking(val text: String) : ChatItem

    data class Plan(val steps: List<Pair<String, Boolean>>) : ChatItem

    data class Tool(val name: String, val target: String, val summary: String, val output: String, val ok: Boolean = true) : ChatItem

    /** A one-line event such as "Conversation compacted". */
    data class Marker(val text: String) : ChatItem
}

/** One entry of the Chief conversation. */
sealed interface ChiefItem {
    data class Prompt(val text: String) : ChiefItem

    /** A reply with the updates it worked through folded above it. */
    data class Fold(val summary: String, val updates: List<String>, val text: String) : ChiefItem

    data class Event(val text: String) : ChiefItem
}

/** Agent transcripts and the Chief conversation; real ones will come from motty-host. */
interface ChatSource {
    fun transcript(agent: Agent): List<ChatItem>

    fun send(agent: Agent, text: String)

    val chief: List<ChiefItem>

    fun sendToChief(text: String)
}

class FakeChatSource(private val agents: AgentSource) : ChatSource {
    private val sent = mutableStateMapOf<String, List<String>>()
    private val chiefItems = mutableStateListOf<ChiefItem>(
        ChiefItem.Prompt("What is everyone doing? I want 0.2 out today."),
        ChiefItem.Fold(
            "3 updates · reminder in 30m",
            listOf("Fix the flaky reconnect test: editing the test", "Merge conflicting notes: tests running", "Invoice totals: finished"),
            "The reconnect test fix is close and the notes merge is still running its tests. The invoice fix is done. " +
                "I'll check CI on main in half an hour and ask whether 0.2 ships.",
        ),
        ChiefItem.Event("[motty] Ship the settings redesign wants to run git push origin main"),
        ChiefItem.Fold(
            "1 update",
            listOf("Ship the settings redesign: waiting for approval"),
            "The settings agent wants to push to main. That publishes the build, so I'm asking you first.",
        ),
    )

    override fun transcript(agent: Agent): List<ChatItem> = buildList {
        add(ChatItem.User(promptFor(agent), withImage = agent.id == "a3"))
        add(ChatItem.Thinking("Look at where this lives first, then make the smallest change that fixes it."))
        add(ChatItem.Tool("Read", "${agent.project}/README.md", "Read 64 lines", "# ${agent.project}\n…"))
        add(ChatItem.Tool("Grep", "\"${agent.title.split(' ').last()}\"", "Found 3 files", "src/a.kt\nsrc/b.kt\ntest/c.kt"))
        add(ChatItem.Assistant("Found it. Here's the plan:"))
        add(ChatItem.Plan(listOf("Find every call site" to true, "Make the change behind a small helper" to true, "Add tests and run the suite" to false)))
        add(ChatItem.Tool("Update", "src/${agent.project}/Main.kt", "+12 −3", "- old line\n+ new line\n+ another new line"))
        add(ChatItem.Tool("Bash", "./test.sh", "14 pass · 0 fail", "ok  14 tests"))
        add(ChatItem.Marker("Conversation compacted"))
        add(ChatItem.Assistant(agent.lastReply))
        for (text in sent[agent.id].orEmpty()) {
            add(ChatItem.User(text))
            add(ChatItem.Assistant("Got it — on it. (Preview: replies come from the agent once Chat View is wired to motty-host.)"))
        }
    }

    private fun promptFor(agent: Agent): String = when (agent.id) {
        "a3" -> "This test fails about one run in five on CI, see the screenshot. Make it reliable."
        else -> "${agent.title}. Keep the change small and tell me before anything destructive."
    }

    override fun send(agent: Agent, text: String) {
        sent[agent.id] = sent[agent.id].orEmpty() + text
        agents.reply(agent.id, text)
    }

    override val chief: List<ChiefItem> get() = chiefItems

    override fun sendToChief(text: String) {
        chiefItems += ChiefItem.Prompt(text)
        chiefItems += ChiefItem.Fold("1 update", listOf("Checked every host"), "Noted. (Preview: the Chief answers once it runs on a host.)")
    }
}
