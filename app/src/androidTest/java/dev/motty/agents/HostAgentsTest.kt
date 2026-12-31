package dev.motty.agents

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.data.Host
import dev.motty.features.agents.AgentKind
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/** `motty-host sessions --json` to inbox rows: groups, asks, titles and ids. */
@RunWith(AndroidJUnit4::class)
class HostAgentsTest {
    private val host = Host(id = "h1", name = "lagoon", hostname = "lagoon.local", username = "me")
    private val now = Instant.parse("2026-12-31T12:00:00Z")

    @Test
    fun groupsAndAsks() {
        val agents = HostAgents.parseSessions(SESSIONS).associate { it.pane to HostAgents.toAgent(host, it, now) }
        assertEquals(6, agents.size)

        val approval = agents.getValue("%1")
        assertEquals(AgentState.NEEDS_YOU, approval.state)
        assertEquals(Ask.Approval("Bash", "make build", answerable = true), approval.ask)
        assertEquals("Sign-in timeout", approval.title)
        assertEquals("opus-5-5", approval.model)
        assertEquals("motty", approval.project)
        assertEquals("lagoon", approval.host)
        assertEquals(2, approval.minutesAgo)
        assertEquals("All tests pass.\n\nReady to push.", approval.lastReply)
        assertEquals("live:h1:%1", approval.id)
        val live = approval.live!!
        assertEquals("r1", live.requestId)
        assertEquals("work", live.tmuxSession)
        assertEquals("5f0c", live.sessionId)

        val question = agents.getValue("%2")
        assertEquals(AgentState.NEEDS_YOU, question.state)
        assertEquals(Ask.Question("Pick a library", emptyList()), question.ask)
        // No title from the pane: the last prompt names it.
        assertEquals("which pdf library?", question.title)

        val working = agents.getValue("%3")
        assertEquals(AgentState.WORKING, working.state)
        assertEquals(AgentKind.CODEX, working.kind)
        assertNull(working.ask)

        assertEquals(AgentState.DONE, agents.getValue("%4").state)
        assertEquals(AgentState.IDLE, agents.getValue("%5").state)

        // OpenCode's prompt has no answer path: only the terminal can take it.
        val opencode = agents.getValue("%6")
        assertEquals(AgentKind.OPENCODE, opencode.kind)
        assertFalse((opencode.ask as Ask.Approval).answerable)
        assertNull(opencode.live!!.requestId)
        assertEquals("notes", opencode.title)
    }

    @Test
    fun liveIdsAreRecognized() {
        assertTrue(HostAgents.isLive(HostAgents.agentId("h1", "%3")))
        assertFalse(HostAgents.isLive("a1"))
    }

    private companion object {
        val SESSIONS = """
            {"version":1,"host":"lagoon","tmux":true,"sessions":[
              {"name":"work","attached":false,"windows":2,"agents":[
                {"agent":"claude","status":"waiting_approval","category":"approval_required","agent_session":"5f0c","window":"1","pane":"%1",
                 "cwd":"/src/motty","message":"Bash: make build","updated":"2026-12-31T11:58:00Z","title":"Sign-in timeout",
                 "model":"claude-opus-5-5","prompt":"add a timeout","last_reply":"All tests pass.\n\nReady to push.",
                 "approval":{"id":"r1","tool":"Bash","detail":"make build","answerable":true}},
                {"agent":"claude","status":"waiting_input","window":"1","pane":"%2","cwd":"/src/kanzlei","message":"Pick a library",
                 "updated":"2026-12-31T11:59:00Z","prompt":"which pdf library?"},
                {"agent":"codex","status":"working","window":"2","pane":"%3","cwd":"/src/motty","updated":"2026-12-31T11:50:00Z"}
              ]},
              {"name":"later","attached":false,"windows":1,"agents":[
                {"agent":"claude","status":"done","window":"0","pane":"%4","updated":"2026-12-31T11:30:00Z"},
                {"agent":"claude","status":"done","window":"0","pane":"%5","updated":"2026-12-31T09:00:00Z"},
                {"agent":"opencode","status":"waiting_approval","window":"0","pane":"%6","cwd":"/src/notes","message":"bash rm -rf build",
                 "updated":"2026-12-31T11:59:30Z"}
              ]},
              {"name":"empty","attached":true,"windows":1,"agents":[]}
            ]}
        """.trimIndent()
    }
}
