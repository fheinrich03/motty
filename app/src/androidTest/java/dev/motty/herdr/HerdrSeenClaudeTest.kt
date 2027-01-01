package dev.motty.herdr

import android.Manifest
import android.os.Build
import android.util.Log
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.MainActivity
import dev.motty.MottyViewModel
import dev.motty.agents.LiveAgentSource
import dev.motty.data.AppSettings
import dev.motty.data.AuthMethod
import dev.motty.data.HomeView
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.features.Features
import dev.motty.nav.Route
import dev.motty.push.AgentNotifier
import dev.motty.session.LiveSessionStore
import dev.motty.session.SessionTarget
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.ui.Screenshots
import kotlinx.coroutines.runBlocking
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
 * MT-34: a Claude Code that only herdr knows (its pane reports the session id, motty-host has no
 * hook status for it) opens in Chat View like a hooked one. herdr 0.9.5 and motty-host on the CI
 * runner: a pane gets `pane report-agent` with a session id, the transcript is written directly
 * (the runner has no Claude Code), no hook runs. With Show as Chat on, a tap on the agent in
 * Spaces must open Chat View with that transcript; the session attached, the toolbar offers the
 * Chat View key and Show as Chat switches to it.
 *
 * Every step is written to `seen-claude.txt` in the test output.
 */
@RunWith(AndroidJUnit4::class)
class HerdrSeenClaudeTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val log = StringBuilder()

    private fun note(line: String) {
        Log.i("HerdrSeenClaudeTest", line)
        log.append(line).append('\n')
    }

    @Test
    fun agentOnlyHerdrSeesOpensInChatView() {
        val args = InstrumentationRegistry.getArguments()
        val hostname = args.getString("sshHost")
        assumeTrue("no sshd configured", hostname != null)
        val port = args.getString("sshPort")!!.toInt()
        val user = args.getString("sshUser")!!
        val password = args.getString("sshPassword")!!
        val shell = Shell(hostname!!, port, user, password, KnownHostRepository(context.filesDir))
        assumeTrue("herdr is not installed on the test host", shell.run("command -v herdr").isNotBlank())

        val pair = SshKeys.generateEd25519("seen-claude@motty")
        shell.run("mkdir -p ~/.ssh && chmod 700 ~/.ssh && echo '${pair.publicKey}' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
        val key = SshKeyRepository(context.filesDir).add("seen-claude", pair.publicKey, pair.privateKey)
        val host = Host(name = "seen-claude", hostname = hostname, port = port, username = user, auth = AuthMethod.KEY, keyId = key.id)
        val hosts = HostRepository(context.filesDir)
        hosts.save(host)
        LiveSessionStore(context.filesDir).clear()
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        Features.inboxOverride = null
        shell.stopSession()
        val showAsChatBefore = AppSettings.showAsChat.value
        var scenario: ActivityScenario<MainActivity>? = null
        var previousView: HomeView? = null
        val problems = mutableListOf<String>()
        val projectDir = "/home/$user/.claude/projects/-home-$user-seen-claude"

        try {
            shell.run("setsid -f herdr --session $SESSION server >/dev/null 2>&1 </dev/null")
            awaitHost("herdr server") { shell.herdr("workspace list").contains("workspace_list") }
            val pane = shell.herdrJson("workspace create --label seen").getJSONObject("root_pane").getString("pane_id")
            shell.write("$projectDir/$AGENT_SESSION.jsonl", transcriptLines(user).joinToString("\n", postfix = "\n"))
            // herdr detects the agent by the pane's foreground process name: a `claude` that only sleeps.
            shell.run("mkdir -p ~/seen-claude-bin && ln -sf \"\$(command -v sleep)\" ~/seen-claude-bin/claude")
            shell.herdr("pane run $pane ${quote("~/seen-claude-bin/claude 600")}")
            awaitHost("herdr to detect Claude Code") {
                shell.herdr("pane list").also { note("pane list: $it") }.contains("\"agent\":\"claude\"")
            }
            // What herdr's own Claude Code integration does; motty-host's hook never runs.
            shell.herdr("pane report-agent $pane --source herdr:claude --agent claude --state idle --agent-session-id $AGENT_SESSION")
            awaitHost("herdr to report the agent session") {
                shell.herdr("pane list").also { note("pane list: $it") }.contains(AGENT_SESSION)
            }
            val sessions = shell.run("~/.local/bin/motty-host sessions --json")
            note("motty-host sessions: $sessions")
            assertTrue("motty-host lists no agent for the pane:\n$sessions", sessions.contains("\"agent_session\": \"$AGENT_SESSION\""))
            assertTrue("a hook status exists although no hook ran", shell.run("ls ~/.local/state/motty-host/agents 2>/dev/null").isBlank())

            val inbox = LiveAgentSource.get(context)
            lateinit var agentId: String
            awaitHost("the agent in the inbox") {
                runBlocking { inbox.refreshNow(listOf(host.id)) }
                inbox.agents.firstOrNull { it.live?.herdr?.pane == pane && it.live?.hostId == host.id }?.also { agentId = it.id } != null
            }
            note("agent: $agentId")

            AppSettings.showAsChat.value = true
            scenario = ActivityScenario.launch(MainActivity::class.java)
            lateinit var model: MottyViewModel
            scenario.onActivity { activity ->
                model = ViewModelProvider(activity)[MottyViewModel::class.java]
                previousView = model.homeView
                model.homeView = HomeView.SPACES
            }

            // Home › Spaces › the agent row.
            val row = "space-agent-$agentId"
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("home-Spaces").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("home-Spaces").performClick()
            compose.waitUntil(20_000) { runCatching { compose.onNodeWithTag("home-list").performScrollToNode(hasTestTag(row)) }.isSuccess }
            compose.onNodeWithTag(row).performClick()
            awaitHost("Chat View", 15_000) { onMain { model.nav.current is Route.Chat } }
            val route = onMain { model.nav.current }
            note("route after the tap: $route")
            Screenshots.take("seen-claude-chat")
            if (route !is Route.Chat || route.target?.herdrSession != SESSION) problems += "tap opened $route, not Chat View on herdr $SESSION"
            else {
                compose.waitUntil(30_000) {
                    compose.onAllNodesWithTag("chat-title").fetchSemanticsNodes().isNotEmpty() &&
                        compose.onAllNodes(hasTestTag("chat-title") and hasText("Seen by herdr")).fetchSemanticsNodes().isNotEmpty()
                }
                compose.waitUntil(10_000) { compose.onAllNodes(hasText("Read the session from herdr.")).fetchSemanticsNodes().isNotEmpty() }
            }

            // Attached to the session: the toolbar offers the Chat View key, Show as Chat applies.
            AppSettings.showAsChat.value = true
            onMain { model.minimize() }
            onMain { model.openLink(AgentNotifier.herdrLink(host.id, SessionTarget.Herdr(SESSION, pane = pane))) }
            awaitHost("the session attached") { onMain { model.session } != null }
            val runsClaude = waitFor(20_000) {
                runBlocking { inbox.refreshNow(listOf(host.id)) }
                onMain { model.sessionRunsClaude } == true
            }
            note("attached: runsClaude=${onMain { model.sessionRunsClaude }} canShowChat=${onMain { model.canShowChat }}")
            if (!runsClaude || !onMain { model.canShowChat }) problems += "attached session: the Chat View key is missing"
            onMain { model.showChat(true) }
            if (!onMain { model.showingChat }) problems += "attached session: Show as Chat did not switch to Chat View"
        } catch (error: Throwable) {
            problems += "aborted: $error"
            note("aborted: ${error.stackTraceToString()}")
        } finally {
            AppSettings.showAsChat.value = showAsChatBefore
            previousView?.let { view -> scenario?.onActivity { ViewModelProvider(it)[MottyViewModel::class.java].homeView = view } }
            scenario?.onActivity { ViewModelProvider(it)[MottyViewModel::class.java].disconnect() }
            scenario?.close()
            shell.stopSession()
            shell.run("rm -rf '$projectDir' ~/seen-claude-bin")
            hosts.delete(host.id)
            note("problems: $problems")
            Screenshots.saveText("seen-claude", log.toString())
        }
        assertEquals("agent only herdr sees: $problems", emptyList<String>(), problems)
    }

    private fun quote(text: String) = "'" + text.replace("'", "'\\''") + "'"

    private fun transcriptLines(user: String): List<String> {
        val cwd = "/home/$user/seen-claude"
        val common = """"sessionId":"$AGENT_SESSION","cwd":"$cwd","gitBranch":"main""""
        return listOf(
            """{"type":"permission-mode","permissionMode":"default","sessionId":"$AGENT_SESSION"}""",
            """{"type":"user","uuid":"u1","timestamp":"2026-12-31T10:00:00Z",$common,"message":{"role":"user","content":"Read the session from herdr."}}""",
            """{"type":"ai-title","aiTitle":"Seen by herdr","sessionId":"$AGENT_SESSION"}""",
            """{"type":"assistant","uuid":"a1","timestamp":"2026-12-31T10:00:01Z",$common,"message":{"id":"m1","model":"claude-opus-5-5","content":[{"type":"text","text":"Done reading."}]}}""",
        )
    }

    private fun waitFor(timeoutMillis: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(500)
        }
        return condition()
    }

    private fun awaitHost(what: String, timeoutMs: Long = 30_000, condition: () -> Boolean) {
        if (!waitFor(timeoutMs, condition)) throw AssertionError("timed out waiting for $what")
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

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

        fun herdr(arguments: String): String = run("herdr --session $SESSION $arguments 2>&1")

        fun herdrJson(arguments: String): JSONObject = JSONObject(herdr(arguments)).getJSONObject("result")

        fun stopSession() {
            run("herdr session stop $SESSION >/dev/null 2>&1; herdr session delete $SESSION >/dev/null 2>&1; true")
        }
    }

    private companion object {
        const val SESSION = "motty-ci-seen-claude"
        const val AGENT_SESSION = "6a1c9d20-0000-4000-8000-0000000034a1"
    }
}
