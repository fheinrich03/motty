package dev.motty.features.chat

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.ui.agents.ChatActions
import dev.motty.ui.agents.LiveChatScreen
import dev.motty.ui.design.MottyTheme
import net.schmizz.sshj.SSHClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * Chat View on screen against motty-host on the CI runner: a Claude Code session (its status and
 * transcript written directly, the runner has no Claude Code) waits for approval in a tmux pane.
 * The screen shows the title, Markdown, tool cards and the approval bar, and its composer types
 * into the pane.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LiveChatScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun showsTheSessionAndTypesIntoThePane() {
        val args = InstrumentationRegistry.getArguments()
        val sshHost = args.getString("sshHost")
        assumeTrue("no sshd configured", sshHost != null)
        val port = args.getString("sshPort")!!.toInt()
        val user = args.getString("sshUser")!!
        val password = args.getString("sshPassword")!!
        // Chat View reads hosts, keys and host keys from the app's own files.
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        val pair = SshKeys.generateEd25519("chat-ui-test@motty")
        val transcript = "/home/$user/.claude/projects/-home-$user-motty/$AGENT_SESSION.jsonl"
        val statusFile = "~/.local/state/motty-host/agents/claude-$AGENT_SESSION.json"

        SshConnector.connect(sshHost!!, port, user, SshAuth.Password(password), TofuHostKeyVerifier(KnownHostRepository(dir)) { true }).use { client ->
            exec(client, "mkdir -p ~/.ssh && chmod 700 ~/.ssh && echo '${pair.publicKey}' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
            exec(client, "tmux kill-session -t $SESSION 2>/dev/null; tmux new-session -d -s $SESSION -x 100 -y 30 cat")
            write(client, transcript, transcriptLines(user).joinToString("\n", postfix = "\n"))
            exec(
                client,
                "P=\$(tmux display-message -p -t $SESSION '#{pane_id}'); mkdir -p ~/.local/state/motty-host/agents && " +
                    "printf '{\"agent\":\"claude\",\"agent_session\":\"$AGENT_SESSION\",\"status\":\"waiting_approval\"," +
                    "\"category\":\"approval_required\",\"cwd\":\"/home/$user/motty\",\"updated\":\"%s\"," +
                    "\"tmux\":{\"session\":\"$SESSION\",\"window\":\"0\",\"pane\":\"%s\"},\"transcript_path\":\"$transcript\"}' " +
                    "\"\$(date -u +%Y-%m-%dT%H:%M:%SZ)\" \"\$P\" > $statusFile",
            )
        }
        val keys = SshKeyRepository(dir)
        val hosts = HostRepository(dir)
        val key = keys.add("chat-ui-test", pair.publicKey, pair.privateKey)
        val host = Host(name = "chat-ui-test", hostname = sshHost, port = port, username = user, auth = AuthMethod.KEY, keyId = key.id)
        hosts.save(host)
        try {
            var backs = 0
            var toTerminal = 0
            rule.setContent {
                MottyTheme {
                    LiveChatScreen(
                        ChatTarget(host.id, tmuxSession = SESSION),
                        ChatActions(back = { backs++ }, open = {}, webServers = {}, terminal = { toTerminal++ }),
                    )
                }
            }
            rule.waitUntilAtLeastOneExists(hasTestTag("chat-title") and hasText("UI test chat"), 30_000)
            // The same top bar as Terminal View: back, the view toggle on Chat, Diff, Web preview, overflow.
            for (tag in listOf("session-top-bar", "session-back", "session-view-chat", "session-view-terminal", "session-diff", "session-web-preview")) {
                rule.onNodeWithTag(tag).assertExists()
            }
            rule.onNodeWithTag("session-view-chat").assertIsSelected()
            rule.onNodeWithTag("session-view-terminal").performClick()
            assertEquals(1, toTerminal)
            rule.onNodeWithTag("session-back").performClick()
            assertEquals(1, backs)
            rule.waitUntilAtLeastOneExists(hasText("Bash · bun test auth"), 10_000)
            rule.waitUntilAtLeastOneExists(hasText("Ship the timeout"), 5_000)
            rule.waitUntilAtLeastOneExists(hasText("val timeout = 10.seconds"), 5_000)
            rule.waitUntilAtLeastOneExists(hasText("Run tests"), 5_000)
            // Edit and Bash; TodoWrite is the plan.
            assertEquals(2, rule.onAllNodesWithTag("tool-card").fetchSemanticsNodes().size)
            rule.onAllNodesWithTag("tool-card").onFirst().performClick()
            rule.waitForIdle()

            rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("chat-composer"))).performTextInput("echo from chat")
            rule.onNodeWithContentDescription("Send").performClick()
            val deadline = System.currentTimeMillis() + 15_000
            var screen = ""
            SshConnector.connect(sshHost, port, user, SshAuth.PrivateKey(pair.privateKey), TofuHostKeyVerifier(KnownHostRepository(dir)) { false }).use { client ->
                try {
                    while (System.currentTimeMillis() < deadline) {
                        screen = output(client, "tmux capture-pane -p -t $SESSION")
                        // cat echoes the typed line, then prints it again after Enter.
                        if (screen.lines().count { it.trim() == "echo from chat" } >= 2) break
                        Thread.sleep(250)
                    }
                    assertTrue("pane shows:\n$screen", screen.lines().count { it.trim() == "echo from chat" } >= 2)
                    // Checked before the cleanup: without the session the next poll hides the composer.
                    rule.onNodeWithTag("chat-composer").assertExists()

                    // Two prompts in a row: both show greyed at once and stay in send order, and the
                    // pane gets them in that order. The test transcript never brings them back.
                    val composer = rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("chat-composer")))
                    for (prompt in listOf("quick one", "quick two")) {
                        composer.performTextInput(prompt)
                        rule.onNodeWithTag("chat-send").performClick()
                    }
                    // The list follows the newest bubble, so an older one may be scrolled out of the window:
                    // the last one is checked on screen, the order in the chat's own list.
                    rule.waitUntilAtLeastOneExists(hasTestTag("pending-message") and hasAnyDescendant(hasText("quick two")), 10_000)
                    val waiting = LiveChat.get(InstrumentationRegistry.getInstrumentation().targetContext, ChatTarget(host.id, tmuxSession = SESSION)).pending
                    assertEquals(listOf("echo from chat", "quick one", "quick two"), waiting.map { it.text })
                    val paneDeadline = System.currentTimeMillis() + 15_000
                    var order = -1
                    while (System.currentTimeMillis() < paneDeadline && order < 0) {
                        screen = output(client, "tmux capture-pane -p -t $SESSION")
                        val one = screen.indexOf("quick one")
                        val two = screen.lastIndexOf("quick two")
                        if (one >= 0 && two > one) order = one
                        if (order < 0) Thread.sleep(250)
                    }
                    assertTrue("pane shows:\n$screen", order >= 0)
                } finally {
                    exec(client, "tmux kill-session -t $SESSION; rm -f $statusFile; rm -rf ~/.claude/projects/-home-$user-motty")
                }
            }
        } finally {
            hosts.delete(host.id)
            keys.delete(key.id)
        }
    }

    private fun transcriptLines(user: String): List<String> {
        val cwd = "/home/$user/motty"
        val common = """"sessionId":"$AGENT_SESSION","cwd":"$cwd","gitBranch":"main""""
        return listOf(
            """{"type":"permission-mode","permissionMode":"default","sessionId":"$AGENT_SESSION"}""",
            """{"type":"user","uuid":"u1","timestamp":"2026-12-31T10:00:00Z",$common,"message":{"role":"user","content":"Add a timeout to the sign-in request."}}""",
            """{"type":"ai-title","aiTitle":"UI test chat","sessionId":"$AGENT_SESSION"}""",
            """{"type":"assistant","uuid":"a1","timestamp":"2026-12-31T10:00:01Z",$common,"message":{"id":"m1","model":"claude-opus-5-5","content":[{"type":"text","text":"## Plan\n\n> Keep it small.\n\n- Ship the timeout\n\n```kotlin\nval timeout = 10.seconds\n```"}]}}""",
            """{"type":"assistant","uuid":"a2","timestamp":"2026-12-31T10:00:02Z",$common,"message":{"id":"m2","content":[{"type":"tool_use","id":"toolu_e","name":"Edit","input":{"file_path":"$cwd/src/auth.kt","old_string":"fetch(url)","new_string":"fetch(url, timeout)"}}]}}""",
            """{"type":"user","uuid":"r2","timestamp":"2026-12-31T10:00:03Z",$common,"message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"toolu_e","content":"ok"}]},"toolUseResult":{"structuredPatch":[{"lines":["-fetch(url)","+fetch(url, timeout)"]}]}}""",
            """{"type":"assistant","uuid":"a3","timestamp":"2026-12-31T10:00:04Z",$common,"message":{"id":"m3","content":[{"type":"tool_use","id":"toolu_t","name":"TodoWrite","input":{"todos":[{"content":"Add the timeout","status":"completed"},{"content":"Run tests","status":"in_progress"}]}}]}}""",
            """{"type":"user","uuid":"r3","timestamp":"2026-12-31T10:00:05Z",$common,"message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"toolu_t","content":"ok"}]}}""",
            """{"type":"assistant","uuid":"a4","timestamp":"2026-12-31T10:00:06Z",$common,"message":{"id":"m4","content":[{"type":"tool_use","id":"toolu_b","name":"Bash","input":{"command":"bun test auth","description":"Run tests"}}]}}""",
        )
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

    private companion object {
        const val SESSION = "chat-ui-test"
        const val AGENT_SESSION = "9d2e4f60-0000-4000-8000-00000000c4a8"
    }
}
