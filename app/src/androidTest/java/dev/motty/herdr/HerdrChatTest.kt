package dev.motty.herdr

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.features.chat.ChatTarget
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.ui.agents.ChatActions
import dev.motty.ui.agents.LiveChatScreen
import dev.motty.ui.design.MottyTheme
import net.schmizz.sshj.common.IOUtils
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * Chat View for Claude Code in herdr, against herdr 0.9.5 and motty-host on the CI runner: Claude
 * Code's prompt hook runs inside a herdr pane (the runner has no Claude Code, the transcript is
 * written directly), Chat View on the herdr session loads that session, and its composer types
 * into the pane, where cat shows the text. No herdr client is attached.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class HerdrChatTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun chatViewReadsAHerdrPaneAndTypesIntoIt() {
        val args = InstrumentationRegistry.getArguments()
        val hostname = args.getString("sshHost")
        assumeTrue("no sshd configured", hostname != null)
        val port = args.getString("sshPort")!!.toInt()
        val user = args.getString("sshUser")!!
        val password = args.getString("sshPassword")!!
        // Chat View reads hosts, keys and host keys from the app's own files.
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        val shell = Shell(hostname!!, port, user, password, KnownHostRepository(dir))
        assumeTrue("herdr is not installed on the test host", shell.run("command -v herdr").isNotBlank())

        val pair = SshKeys.generateEd25519("herdr-chat@motty")
        shell.run("mkdir -p ~/.ssh && chmod 700 ~/.ssh && echo '${pair.publicKey}' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
        val keys = SshKeyRepository(dir)
        val hosts = HostRepository(dir)
        val key = keys.add("herdr-chat", pair.publicKey, pair.privateKey)
        val host = Host(name = "herdr-chat", hostname = hostname, port = port, username = user, auth = AuthMethod.KEY, keyId = key.id)
        hosts.save(host)
        val transcript = "/home/$user/.claude/projects/-home-$user-herdr-chat/$AGENT_SESSION.jsonl"
        shell.stopSession()

        try {
            shell.run("setsid -f herdr --session $SESSION server >/dev/null 2>&1 </dev/null")
            awaitHost("herdr server") { shell.herdr("workspace list").contains("workspace_list") }
            val pane = shell.herdrJson("workspace create --label chat").getJSONObject("root_pane").getString("pane_id")
            shell.write(transcript, transcriptLines(user).joinToString("\n", postfix = "\n"))

            // Claude Code's prompt hook, run in the pane; then cat takes over the pane's input.
            val hook = """{"session_id":"$AGENT_SESSION","transcript_path":"$transcript","cwd":"/home/$user/herdr-chat","hook_event_name":"UserPromptSubmit","prompt":"Add a timeout"}"""
            shell.herdr("pane run $pane ${quote("printf '%s' ${quote(hook)} | ~/.local/bin/motty-host hook claude; echo motty-ready; cat")}")
            awaitHost("the agent in its herdr pane") { shell.run("~/.local/bin/motty-host sessions --json").contains("\"pane\": \"$pane\"") }
            awaitHost("cat in the pane") { shell.screen(pane).lines().any { it.trim() == "motty-ready" } }

            rule.setContent {
                MottyTheme {
                    LiveChatScreen(ChatTarget(host.id, herdrSession = SESSION), ChatActions(back = {}, open = {}, webServers = {}, terminal = null))
                }
            }
            rule.waitUntilAtLeastOneExists(hasTestTag("chat-title") and hasText("Herdr chat"), 30_000)
            rule.waitUntilAtLeastOneExists(hasText("Add a timeout to the sign-in request."), 5_000)
            rule.waitUntilAtLeastOneExists(hasText("Ship the timeout"), 5_000)

            rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("chat-composer"))).performTextInput("echo from herdr chat")
            rule.onNodeWithContentDescription("Send").performClick()
            var screen = ""
            awaitHost("the text in the pane") {
                screen = shell.screen(pane)
                // cat echoes the typed line, then prints it again after Enter.
                screen.lines().count { it.trim() == "echo from herdr chat" } >= 2
            }
            assertTrue("pane shows:\n$screen", screen.lines().count { it.trim() == "echo from herdr chat" } >= 2)
        } finally {
            shell.stopSession()
            shell.run("rm -f ~/.local/state/motty-host/agents/claude-$AGENT_SESSION.json; rm -rf ~/.claude/projects/-home-$user-herdr-chat")
            hosts.delete(host.id)
            keys.delete(key.id)
        }
    }

    private fun transcriptLines(user: String): List<String> {
        val cwd = "/home/$user/herdr-chat"
        val common = """"sessionId":"$AGENT_SESSION","cwd":"$cwd","gitBranch":"main""""
        return listOf(
            """{"type":"permission-mode","permissionMode":"default","sessionId":"$AGENT_SESSION"}""",
            """{"type":"user","uuid":"u1","timestamp":"2026-12-31T10:00:00Z",$common,"message":{"role":"user","content":"Add a timeout to the sign-in request."}}""",
            """{"type":"ai-title","aiTitle":"Herdr chat","sessionId":"$AGENT_SESSION"}""",
            """{"type":"assistant","uuid":"a1","timestamp":"2026-12-31T10:00:01Z",$common,"message":{"id":"m1","model":"claude-opus-5-5","content":[{"type":"text","text":"- Ship the timeout"}]}}""",
        )
    }

    private fun awaitHost(what: String, timeoutMs: Long = 30_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(500)
        }
        throw AssertionError("timed out waiting for $what")
    }

    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    /** Commands on the test host over a password login. */
    private class Shell(
        private val hostname: String,
        private val port: Int,
        private val user: String,
        private val password: String,
        private val knownHosts: KnownHostRepository,
    ) {
        private fun <T> connected(block: (net.schmizz.sshj.SSHClient) -> T): T =
            SshConnector.connect(hostname, port, user, SshAuth.Password(password), TofuHostKeyVerifier(knownHosts) { true }).use(block)

        fun run(command: String): String = connected { client ->
            client.startSession().use { session ->
                val exec = session.exec(command)
                exec.join(20, TimeUnit.SECONDS)
                IOUtils.readFully(exec.inputStream).toString(Charsets.UTF_8.name())
            }
        }

        fun write(path: String, text: String) = connected { client ->
            client.startSession().use { session ->
                val exec = session.exec("mkdir -p \"\$(dirname '$path')\" && cat > '$path'")
                exec.outputStream.use { it.write(text.toByteArray()) }
                exec.join(20, TimeUnit.SECONDS)
                assertEquals(0, exec.exitStatus)
            }
        }

        fun herdr(arguments: String): String = run("herdr --session $SESSION $arguments 2>/dev/null")

        fun herdrJson(arguments: String): JSONObject = JSONObject(herdr(arguments)).getJSONObject("result")

        fun screen(pane: String): String = herdr("pane read $pane --source visible")

        fun stopSession() {
            run("herdr session stop $SESSION >/dev/null 2>&1; herdr session delete $SESSION >/dev/null 2>&1; true")
        }
    }

    private companion object {
        const val SESSION = "motty-ci-chat"
        const val AGENT_SESSION = "5e3f7a10-0000-4000-8000-00000000c4a9"
    }
}
