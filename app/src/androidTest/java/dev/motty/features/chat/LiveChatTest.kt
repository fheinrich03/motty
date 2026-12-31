package dev.motty.features.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.KnownHostRepository
import dev.motty.push.HostHelper
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.ui.agents.Markdown
import dev.motty.ui.agents.MdBlock
import dev.motty.ui.agents.toolLabel
import net.schmizz.sshj.SSHClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Chat View: merging motty-host's pages, the Markdown reader, and against a real host on the CI
 * runner the whole path: a Claude Code hook inside tmux records the transcript, `motty-host chat`
 * pages it, `send` types into the pane.
 */
@RunWith(AndroidJUnit4::class)
class LiveChatTest {
    private fun item(json: String) = JSONObject(json)

    @Test
    fun resultsFoldIntoTheirToolCalls() {
        val first = listOf(
            item("""{"id":"u1#0","kind":"user","text":"Run the tests"}"""),
            item("""{"id":"a1#0","kind":"tool_use","tool_use_id":"t1","name":"Bash","target":"npm test"}"""),
        )
        val log = ChatLog().append(first)
        val call = log.items[1] as LiveItem.Tool
        assertNull(call.result)

        // The result comes in the next poll; the same items again change nothing.
        val next = log.append(first + item("""{"id":"r1#0","kind":"tool_result","tool_use_id":"t1","summary":"","output":"4 passed"}"""))
        assertEquals(2, next.items.size)
        assertEquals("4 passed", (next.items[1] as LiveItem.Tool).result?.output)

        // A page that starts with a result keeps it until an earlier page brings the call.
        val tail = ChatLog().append(
            listOf(
                item("""{"id":"r0#0","kind":"tool_result","tool_use_id":"t0","is_error":true,"summary":"Denied"}"""),
                item("""{"id":"a2#0","kind":"assistant","text":"OK, I won't."}"""),
                item("""{"id":"x#0","kind":"something_new"}"""),
            ),
        )
        assertEquals(1, tail.items.size)
        val full = tail.prepend(listOf(item("""{"id":"a0#0","kind":"tool_use","tool_use_id":"t0","name":"Bash","target":"git push"}""")))
        val pushed = full.items.first() as LiveItem.Tool
        assertEquals("Denied", pushed.result?.summary)
        assertTrue(pushed.result!!.isError)
        assertEquals(listOf("a0#0", "a2#0"), full.items.map { it.id })
    }

    @Test
    fun pagesParse() {
        val page = ChatPage.parse(
            """{"version":1,"found":true,"agent_session":"s1","tmux_session":"work","pane":"%3","title":"Fix it",
               "permission_mode":"default","status":"waiting_approval","pending":{"tool_use_id":"t1","name":"Edit","target":"a.kt"},
               "reset":false,"cursor":"s1:10","before":"","items":[{"id":"a#0","kind":"tool_use","name":"TodoWrite",
               "todos":[{"text":"Find it","status":"completed"},{"text":"Fix it","status":"pending"}]}]}""",
        )
        assertTrue(page.found)
        assertEquals("%3", page.pane)
        assertEquals("s1:10", page.cursor)
        assertNull(page.before)
        assertEquals(PendingApproval("t1", "Edit", "a.kt", ""), page.pending)
        val plan = ChatLog().append(page.items).items.single() as LiveItem.Tool
        assertEquals(listOf(true, false), plan.todos.map { it.done })
        assertEquals("Update", toolLabel("Edit"))
        assertEquals("notes · search", toolLabel("mcp__notes__search"))

        val missing = ChatPage.parse("""{"version":1,"found":false,"reason":"No Claude Code session found here.","pending":null,"items":[]}""")
        assertFalse(missing.found)
        assertNull(missing.pending)
    }

    @Test
    fun markdownBlocksAndInlineStyles() {
        val blocks = Markdown.blocks(
            """
            # Plan
            The fetch in `sign-in.ts` has **no** timeout.

            1. Abort after 10 s
            2. Show a [Retry](https://example.com) button
            - nested
            ```kotlin
            val x = 1
            ```
            | a | b |
            |---|---|
            > quoted
            ---
            """.trimIndent(),
        )
        assertEquals(MdBlock.Heading(1, "Plan"), blocks[0])
        assertEquals(MdBlock.Paragraph("The fetch in `sign-in.ts` has **no** timeout."), blocks[1])
        assertEquals(MdBlock.ListItem("1.", 0, "Abort after 10 s"), blocks[2])
        assertEquals(MdBlock.ListItem("•", 0, "nested"), blocks[4])
        assertEquals(MdBlock.Code("val x = 1"), blocks[5])
        assertEquals(MdBlock.Code("| a | b |\n|---|---|"), blocks[6])
        assertEquals(MdBlock.Quote("quoted"), blocks[7])
        assertEquals(MdBlock.Rule, blocks[8])

        val inline = Markdown.inline("The fetch in `sign-in.ts` has **no** timeout, see [docs](https://example.com). 2 * 3")
        assertEquals("The fetch in sign-in.ts has no timeout, see docs. 2 * 3", inline.text)
        assertEquals(1, inline.getLinkAnnotations(0, inline.length).size)
        assertTrue(inline.spanStyles.size >= 2)
    }

    @Test
    fun chatPagesAClaudeTranscriptAndSendTypesIntoThePane() {
        val args = InstrumentationRegistry.getArguments()
        val sshHost = args.getString("sshHost")
        assumeTrue("no sshd configured", sshHost != null)
        val port = args.getString("sshPort")!!.toInt()
        val user = args.getString("sshUser")!!
        val password = args.getString("sshPassword")!!
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "chat-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val session = "chat-test"
        val agentSession = "7c1d2e3f-0000-4000-8000-00000000c4a7"
        val transcript = "/home/$user/.claude/projects/-home-$user-motty/$agentSession.jsonl"
        val lines = listOf(
            """{"type":"permission-mode","permissionMode":"default","sessionId":"$agentSession"}""",
            """{"type":"user","uuid":"u1","timestamp":"2026-12-31T10:00:00Z","cwd":"/home/$user/motty","gitBranch":"main","message":{"role":"user","content":"Run the auth tests"}}""",
            """{"type":"ai-title","aiTitle":"Auth tests","sessionId":"$agentSession"}""",
            """{"type":"assistant","uuid":"a1","timestamp":"2026-12-31T10:00:01Z","message":{"model":"claude-opus-5-5","content":[{"type":"tool_use","id":"toolu_1","name":"Bash","input":{"command":"bun test auth","description":"Run tests"}}]}}""",
        )
        SshConnector.connect(sshHost!!, port, user, SshAuth.Password(password), TofuHostKeyVerifier(KnownHostRepository(dir)) { true }).use { client ->
            exec(client, "tmux kill-session -t $session 2>/dev/null; tmux new-session -d -s $session -x 100 -y 30")
            write(client, transcript, lines.joinToString("\n", postfix = "\n"))
            // Claude Code submits a prompt inside tmux: its hook records the session and transcript.
            val hook = """{"session_id":"$agentSession","transcript_path":"$transcript","cwd":"/home/$user/motty","hook_event_name":"UserPromptSubmit","prompt":"Run the auth tests"}"""
            exec(
                client,
                "printf '%s' '$hook' | TMUX=\"\$(tmux display-message -p -t $session '#{socket_path}'),1,0\" " +
                    "TMUX_PANE=\"\$(tmux display-message -p -t $session '#{pane_id}')\" ~/.local/bin/motty-host hook claude",
            )

            val page = ChatPage.parse(HostHelper.run(client, null, listOf("chat", "--tmux-session", session)))
            assertTrue("chat found nothing: ${page.reason}", page.found)
            assertEquals("Auth tests", page.title)
            assertEquals("main", page.branch)
            assertEquals("working", page.status)
            assertNull(page.pending)
            val log = ChatLog().append(page.items)
            assertEquals(listOf("Run the auth tests", "bun test auth"), log.items.map { (it as? LiveItem.User)?.text ?: (it as LiveItem.Tool).target })
            val cursor = checkNotNull(page.cursor)

            // The tool result is appended; the next page brings only it, folded into the call.
            val result = """{"type":"user","uuid":"r1","timestamp":"2026-12-31T10:00:05Z","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"toolu_1","content":"4 pass","is_error":false}]}}"""
            exec(client, "printf '%s\\n' '$result' >> $transcript")
            val next = ChatPage.parse(HostHelper.run(client, null, listOf("chat", "--pane", page.pane, "--after", cursor)))
            assertFalse(next.reset)
            assertEquals(1, next.items.size)
            assertEquals("4 pass", (log.append(next.items).items[1] as LiveItem.Tool).result?.output)

            // The composer's text reaches the pane's shell, quotes and all.
            HostHelper.run(client, null, listOf("send", "--pane", page.pane), "echo \"motty-chat-'ok'\"".toByteArray())
            val deadline = System.currentTimeMillis() + 10_000
            var screen = ""
            while (System.currentTimeMillis() < deadline) {
                screen = output(client, "tmux capture-pane -p -t ${page.pane}")
                if (screen.lines().any { it.trim() == "motty-chat-'ok'" }) break
                Thread.sleep(200)
            }
            assertTrue("pane shows:\n$screen", screen.lines().any { it.trim() == "motty-chat-'ok'" })

            exec(client, "tmux kill-session -t $session; rm -rf ~/.claude/projects/-home-$user-motty")
        }
    }

    private fun exec(client: SSHClient, command: String) {
        client.startSession().use { session ->
            val cmd = session.exec(command)
            val error = cmd.errorStream.readBytes().decodeToString()
            cmd.join(20, TimeUnit.SECONDS)
            assertEquals("`$command` failed: $error", 0, cmd.exitStatus)
        }
    }

    private fun output(client: SSHClient, command: String): String = client.startSession().use { session ->
        val cmd = session.exec(command)
        val text = cmd.inputStream.readBytes().decodeToString()
        cmd.join(20, TimeUnit.SECONDS)
        text
    }

    private fun write(client: SSHClient, path: String, text: String) {
        client.startSession().use { session ->
            val cmd = session.exec("mkdir -p \"\$(dirname '$path')\" && cat > '$path'")
            cmd.outputStream.use { it.write(text.toByteArray()) }
            cmd.join(20, TimeUnit.SECONDS)
            assertEquals(0, cmd.exitStatus)
        }
    }
}
