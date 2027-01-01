package dev.motty.herdr

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.MainActivity
import dev.motty.MottyViewModel
import dev.motty.agents.LiveAgentSource
import dev.motty.data.AuthMethod
import dev.motty.data.HomeStyle
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.features.Features
import dev.motty.session.LiveSessionStore
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import dev.motty.ssh.TofuHostKeyVerifier
import kotlinx.coroutines.runBlocking
import net.schmizz.sshj.common.IOUtils
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * The Spaces menu against herdr 0.9.5 and motty-host on the CI runner: a herdr session with two
 * workspaces and a Claude Code hook in a pane of the first. Spaces shows the agent with the
 * Claude Code icon; the second workspace's three-dot menu closes it after a confirmation, and it
 * is gone from herdr and from Spaces while the first stays.
 */
@RunWith(AndroidJUnit4::class)
class SpacesMenuTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun threeDotMenuClosesWorkspaceAndAgentShowsItsIcon() {
        val args = InstrumentationRegistry.getArguments()
        val hostname = args.getString("sshHost")
        assumeTrue("no sshd configured", hostname != null)
        val port = args.getString("sshPort")!!.toInt()
        val user = args.getString("sshUser")!!
        val password = args.getString("sshPassword")!!
        val knownHosts = KnownHostRepository(context.filesDir)
        val shell = Shell(hostname!!, port, user, password, knownHosts)
        assumeTrue("herdr is not installed on the test host", shell.run("command -v herdr").isNotBlank())

        // A key login with a trusted host key, so the inbox asks motty-host on its own.
        val pair = SshKeys.generateEd25519("spaces-menu@motty")
        shell.run("mkdir -p ~/.ssh && chmod 700 ~/.ssh && echo '${pair.publicKey}' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
        val key = SshKeyRepository(context.filesDir).add("spaces-menu", pair.publicKey, pair.privateKey)
        val host = Host(name = "spaces-menu", hostname = hostname, port = port, username = user, auth = AuthMethod.KEY, keyId = key.id)
        val hosts = HostRepository(context.filesDir)
        hosts.save(host)
        LiveSessionStore(context.filesDir).clear()
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        Features.inboxOverride = null
        shell.stopSession()
        var scenario: ActivityScenario<MainActivity>? = null
        var previousStyle: HomeStyle? = null

        try {
            shell.run("setsid -f herdr --session $SESSION server >/dev/null 2>&1 </dev/null")
            awaitHost("herdr server") { shell.herdr("workspace list").contains("workspace_list") }
            val keep = shell.herdrJson("workspace create --label menu-keep")
            val one = keep.getJSONObject("workspace").getString("workspace_id")
            val agentPane = keep.getJSONObject("root_pane").getString("pane_id")
            val two = shell.herdrJson("workspace create --label menu-close --no-focus").getJSONObject("workspace").getString("workspace_id")

            // Claude Code's Stop hook, run in the first workspace's pane.
            val stop = """{"session_id":"spaces-menu","cwd":"/home/$user","hook_event_name":"Stop","last_assistant_message":"Menu ready."}"""
            shell.herdr("pane run $agentPane ${quote("printf '%s' ${quote(stop)} | ~/.local/bin/motty-host hook claude")}")
            awaitHost("the agent in its herdr pane") { shell.run("~/.local/bin/motty-host sessions --json").contains("\"pane\": \"$agentPane\"") }

            val inbox = LiveAgentSource.get(context)
            awaitHost("the herdr tree in the inbox") {
                runBlocking { inbox.refreshNow(listOf(host.id)) }
                inbox.workspaces.any { it.host == host.label && it.name == SESSION && it.herdr.map { space -> space.id }.containsAll(listOf(one, two)) } &&
                    inbox.agents.any { it.live?.herdr?.pane == agentPane }
            }

            // Home › Spaces: the session's card with both workspaces and the agent with its icon.
            scenario = ActivityScenario.launch(MainActivity::class.java)
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[MottyViewModel::class.java]
                previousStyle = model.homeStyle
                model.homeStyle = HomeStyle.AGENT
            }
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("home-Spaces").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("home-Spaces").performClick()
            val workspaceTwo = "space-herdr-workspace-$SESSION-$two"
            // The list shows what the inbox fetched; it may still be scrolling in.
            compose.waitUntil(20_000) {
                runCatching { compose.onNodeWithTag("home-list").performScrollToNode(hasTestTag("space-herdr-workspace-$SESSION-$one")) }.isSuccess
            }
            compose.onNodeWithTag("space-herdr-workspace-$SESSION-$one").assertIsDisplayed()
            compose.onAllNodesWithTag("agent-icon-CLAUDE", useUnmergedTree = true).onFirst().assertIsDisplayed()

            // The second workspace's three dots › Close workspace › Close.
            compose.onNodeWithTag("home-list").performScrollToNode(hasTestTag(workspaceTwo))
            // On this small emulator screen the Chief button floats over the last row's three dots: scroll them clear of it.
            compose.onNodeWithTag("home-list").performTouchInput { swipeUp() }
            compose.onNodeWithTag("space-herdr-workspace-menu-$SESSION-$two").performClick()
            try {
                compose.waitUntil(10_000) { compose.onAllNodesWithText("Close workspace").fetchSemanticsNodes().isNotEmpty() }
            } catch (timeout: Throwable) {
                throw AssertionError("menu did not open: ${compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().size} roots: ${(0 until 2).joinToString("\n---\n") { index -> runCatching { compose.onAllNodes(isRoot(), useUnmergedTree = true)[index].printToString(maxDepth = 12) }.getOrDefault("none") }}", timeout)
            }
            compose.onNodeWithText("Close workspace").performClick()
            compose.onNodeWithTag("space-confirm").assertIsDisplayed()
            compose.onNodeWithText("Close workspace \u201cmenu-close\u201d?").assertIsDisplayed()
            compose.onNode(hasText("Close") and hasAnyAncestor(hasTestTag("space-confirm"))).performClick()

            awaitHost("$two closed in herdr") { two !in shell.workspaceIds() }
            compose.waitUntil(20_000) { compose.onAllNodesWithTag(workspaceTwo).fetchSemanticsNodes().isEmpty() }
            assertTrue(one in shell.workspaceIds())
            compose.onNodeWithTag("home-list").performScrollToNode(hasTestTag("space-herdr-workspace-$SESSION-$one"))
            compose.onNodeWithTag("space-herdr-workspace-$SESSION-$one").assertIsDisplayed()
        } finally {
            previousStyle?.let { style -> scenario?.onActivity { ViewModelProvider(it)[MottyViewModel::class.java].homeStyle = style } }
            scenario?.close()
            shell.stopSession()
            hosts.delete(host.id)
        }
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
        fun run(command: String): String =
            SshConnector.connect(hostname, port, user, SshAuth.Password(password), TofuHostKeyVerifier(knownHosts) { true }).use { client ->
                client.startSession().use { session ->
                    val exec = session.exec(command)
                    exec.join(20, TimeUnit.SECONDS)
                    IOUtils.readFully(exec.inputStream).toString(Charsets.UTF_8.name())
                }
            }

        fun herdr(arguments: String): String = run("herdr --session $SESSION $arguments 2>/dev/null")

        fun herdrJson(arguments: String): JSONObject = JSONObject(herdr(arguments)).getJSONObject("result")

        fun workspaceIds(): List<String> =
            herdrJson("workspace list").getJSONArray("workspaces").let { list -> (0 until list.length()).map { list.getJSONObject(it).getString("workspace_id") } }

        fun stopSession() {
            run("herdr session stop $SESSION >/dev/null 2>&1; herdr session delete $SESSION >/dev/null 2>&1; true")
        }
    }

    private companion object {
        const val SESSION = "motty-ci-spaces-menu"
    }
}
