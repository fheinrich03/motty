package dev.motty.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.MainActivity
import dev.motty.MottyViewModel
import dev.motty.data.HomeView
import dev.motty.features.Features
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentSource
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.HerdrPlace
import dev.motty.features.agents.HerdrSpace
import dev.motty.features.agents.LiveRef
import dev.motty.features.agents.Workspace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Home inbox marks an agent in a worker's workspace (a subagent) with the └ and filters by kind
 * (Claude Code, Codex, ...) and level (main agent, subagent), both together.
 */
@RunWith(AndroidJUnit4::class)
class InboxFilterTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val model: MottyViewModel get() = ViewModelProvider(rule.activity)[MottyViewModel::class.java]

    private fun sample(id: String, kind: AgentKind, herdrWorkspace: String?) = Agent(
        id = id, kind = kind, title = "Task $id", detail = "", host = "lagoon", project = "work", branch = "", model = "opus",
        context = 0, state = AgentState.WORKING, minutesAgo = 1, lastReply = "",
        live = LiveRef("h1", "", "t", "p", null, null, herdr = herdrWorkspace?.let { HerdrPlace("main", it, "$it:t1", "$it:p1") }),
    )

    private val source = object : AgentSource {
        override val agents = listOf(
            sample("main-claude", AgentKind.CLAUDE, "w1"),
            sample("sub-claude", AgentKind.CLAUDE, "w2"),
            sample("sub-codex", AgentKind.CODEX, "w2"),
            sample("main-codex", AgentKind.CODEX, null),
        )
        override val workspaces = listOf(
            Workspace(
                "lagoon", "main", "", 0, "herdr", emptyList(),
                herdr = listOf(HerdrSpace("w1", "firstmate", true, emptyList()), HerdrSpace("w2", "└ MT-36 · p:abc", false, emptyList())),
            ),
        )

        override fun approve(id: String) {}
        override fun deny(id: String) {}
        override fun answer(id: String, text: String) {}
        override fun reply(id: String, text: String) {}
        override fun setArchived(id: String, archived: Boolean) {}
        override fun setMuted(id: String, muted: Boolean) {}
        override fun setChief(id: String, chief: Boolean) {}
        override fun rename(id: String, title: String) {}
        override fun close(id: String) {}
    }

    @After
    fun reset() {
        Features.inboxOverride = null
        rule.runOnUiThread { model.nav.home() }
    }

    /** The chips sit in a row that scrolls sideways; the later ones start off screen. */
    private fun chip(tag: String) {
        rule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun shown(id: String) = rule.onAllNodesWithTag("agent-$id").fetchSemanticsNodes().isNotEmpty()

    private fun assertShown(vararg ids: String) {
        for (id in listOf("main-claude", "sub-claude", "sub-codex", "main-codex")) {
            assertEquals("agent $id, expected listed: ${ids.toList()}", id in ids, shown(id))
        }
    }

    @Test
    fun subagentsGetTheMarkAndTheFiltersNarrowTheList() {
        Features.inboxOverride = source
        rule.runOnUiThread {
            model.homeView = HomeView.INBOX
            model.nav.home()
        }
        rule.waitForIdle()
        assertShown("main-claude", "sub-claude", "sub-codex", "main-codex")
        rule.onAllNodesWithTag("agent-mark-sub-claude", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithTag("agent-mark-sub-codex", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithTag("agent-mark-main-claude", useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodesWithTag("agent-mark-main-codex", useUnmergedTree = true).assertCountEquals(0)

        chip("inbox-filter-level-SUB")
        assertShown("sub-claude", "sub-codex")
        chip("inbox-filter-kind-CODEX")
        assertShown("sub-codex")
        chip("inbox-filter-level-SUB")
        assertShown("sub-codex", "main-codex")
        chip("inbox-filter-level-MAIN")
        assertShown("main-codex")
        chip("inbox-filter-kind-CODEX")
        assertShown("main-claude", "main-codex")
        chip("inbox-filter-level-MAIN")
        assertShown("main-claude", "sub-claude", "sub-codex", "main-codex")
    }
}
