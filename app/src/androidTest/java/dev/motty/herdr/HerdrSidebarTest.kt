package dev.motty.herdr

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.MainActivity
import dev.motty.MottyViewModel
import dev.motty.agents.LiveAgentSource
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.features.Features
import dev.motty.features.agents.HerdrPlace
import dev.motty.push.AgentNotifier
import dev.motty.session.LiveSessionStore
import dev.motty.session.SessionTarget
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import dev.motty.ssh.TofuHostKeyVerifier
import kotlinx.coroutines.runBlocking
import net.schmizz.sshj.common.IOUtils
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * The terminal sidebar against herdr 0.9.5 and motty-host on the CI runner: a herdr session with
 * two workspaces of two tabs each, an agent hook run inside one of its panes, the app attached to
 * that session over SSH. The sidebar shows both workspaces with their terminal tabs and the agent
 * under the live session;
 * tapping the other workspace, and then a tab, switches the attached session there (checked with
 * herdr itself on the host).
 */
@RunWith(AndroidJUnit4::class)
class HerdrSidebarTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun showsWorkspacesWithTabsAndTapSwitchesWorkspace() {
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
        val pair = SshKeys.generateEd25519("herdr-sidebar@motty")
        shell.run("mkdir -p ~/.ssh && chmod 700 ~/.ssh && echo '${pair.publicKey}' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
        val key = SshKeyRepository(context.filesDir).add("herdr-sidebar", pair.publicKey, pair.privateKey)
        val host = Host(name = "herdr-sidebar", hostname = hostname, port = port, username = user, auth = AuthMethod.KEY, keyId = key.id)
        val hosts = HostRepository(context.filesDir)
        hosts.save(host)
        LiveSessionStore(context.filesDir).clear()
        // Attaching asks for it; the system dialog would cover the app.
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        Features.inboxOverride = null
        shell.stopSession()
        var scenario: ActivityScenario<MainActivity>? = null

        try {
            // Two workspaces with two tabs each; the first one focused.
            shell.run("setsid -f herdr --session $SESSION server >/dev/null 2>&1 </dev/null")
            awaitHost("herdr server") { shell.herdr("workspace list").contains("workspace_list") }
            val one = shell.herdrJson("workspace create --label side-one").getJSONObject("workspace").getString("workspace_id")
            val two = shell.herdrJson("workspace create --label side-two --no-focus").getJSONObject("workspace").getString("workspace_id")
            val build = shell.herdrJson("tab create --workspace $one --label build --no-focus").getJSONObject("tab").getString("tab_id")
            val logsTab = shell.herdrJson("tab create --workspace $two --label logs --no-focus")
            val logs = logsTab.getJSONObject("tab").getString("tab_id")
            val logsPane = logsTab.getJSONObject("root_pane").getString("pane_id")
            assertEquals(one, shell.focusedWorkspace())

            // Claude Code's Stop hook, run in that pane: motty-host finds the pane from herdr's variables.
            val stop = """{"session_id":"herdr-sidebar","cwd":"/home/$user","hook_event_name":"Stop","last_assistant_message":"Sidebar ready."}"""
            shell.herdr("pane run $logsPane ${quote("printf '%s' ${quote(stop)} | ~/.local/bin/motty-host hook claude")}")
            awaitHost("the agent in its herdr pane") { shell.run("~/.local/bin/motty-host sessions --json").contains("\"pane\": \"$logsPane\"") }

            // The app attaches the session in the first workspace.
            scenario = ActivityScenario.launch(MainActivity::class.java)
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[MottyViewModel::class.java].openLink(AgentNotifier.herdrLink(host.id, SessionTarget.Herdr(SESSION, workspace = one)))
            }
            awaitHost("the app attached to $SESSION") { shell.clientPids().size == 1 }
            val client = shell.clientPids().single()

            // The inbox knows the tree and the agent in its pane.
            val inbox = LiveAgentSource.get(context)
            awaitHost("the herdr tree in the inbox") {
                runBlocking { inbox.refreshNow(listOf(host.id)) }
                inbox.workspaces.any { it.host == host.label && it.name == SESSION && it.herdr.map { space -> space.id }.containsAll(listOf(one, two)) } &&
                    inbox.agents.any { it.live?.herdr?.pane == logsPane }
            }
            assertEquals(HerdrPlace(SESSION, two, logs, logsPane), inbox.agents.single { it.live?.herdr?.pane == logsPane }.live!!.herdr)

            // The sidebar shows both workspaces under the live session: their terminal tabs as chips,
            // the tab with the agent as the agent's row instead (MT-31).
            val tabs = listOf(shell.firstTab(one), build, shell.firstTab(two))
            openSidebar()
            for (id in listOf(one, two)) compose.onNodeWithTag("herdr-workspace-$SESSION-$id").assertIsDisplayed()
            // The rows carry a three-dot button, so the last tabs may start below the fold.
            for (id in tabs) {
                compose.onNodeWithTag("sidebar-list").performScrollToNode(hasTestTag("herdr-tab-$SESSION-$id"))
                compose.onNodeWithTag("herdr-tab-$SESSION-$id").assertIsDisplayed()
            }
            val agentRow = "sidebar-agent-${inbox.agents.single { it.live?.herdr?.pane == logsPane }.id}"
            compose.onNodeWithTag("sidebar-list").performScrollToNode(hasTestTag(agentRow))
            compose.onNodeWithTag(agentRow).assertIsDisplayed()
            compose.onNodeWithTag("herdr-tab-$SESSION-$logs").assertDoesNotExist()
            compose.onNodeWithTag("sidebar-list").performScrollToNode(hasTestTag("herdr-workspace-$SESSION-$two"))

            // A tap on the other workspace switches the attached session there, without re-attaching.
            compose.onNodeWithTag("herdr-workspace-$SESSION-$two").performClick()
            awaitHost("$two focused") { shell.focusedWorkspace() == two }
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("sidebar").fetchSemanticsNodes().isEmpty() }

            // A tab of the first workspace: herdr focuses that workspace and tab.
            awaitHost("the inbox seeing $two focused") {
                runBlocking { inbox.refreshNow(listOf(host.id)) }
                inbox.workspaces.single { it.host == host.label && it.name == SESSION }.herdr.single { it.id == two }.focused
            }
            openSidebar()
            compose.onNodeWithTag("sidebar-list").performScrollToNode(hasTestTag("herdr-tab-$SESSION-$build"))
            compose.onNodeWithTag("herdr-tab-$SESSION-$build").performClick()
            awaitHost("$build focused") { shell.focusedWorkspace() == one && shell.activeTab(one) == build }
            assertEquals(listOf(client), shell.clientPids())
        } finally {
            scenario?.onActivity { ViewModelProvider(it)[MottyViewModel::class.java].disconnect() }
            scenario?.close()
            shell.stopSession()
            hosts.delete(host.id)
        }
    }

    /** Opens the sidebar over the terminal; it lists the live host first. */
    private fun openSidebar() {
                compose.waitUntil(15_000) { compose.onAllNodesWithTag("session-overflow").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("session-overflow").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Sessions").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Sessions").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("sidebar").fetchSemanticsNodes().isNotEmpty() }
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

        private fun workspaces() = herdrJson("workspace list").getJSONArray("workspaces").let { list -> (0 until list.length()).map { list.getJSONObject(it) } }

        fun focusedWorkspace(): String? = workspaces().firstOrNull { it.optBoolean("focused") }?.optString("workspace_id")

        fun activeTab(workspace: String): String? = workspaces().firstOrNull { it.optString("workspace_id") == workspace }?.optString("active_tab_id")

        fun firstTab(workspace: String): String =
            herdrJson("tab list --workspace $workspace").getJSONArray("tabs").getJSONObject(0).getString("tab_id")

        /** herdr runs the TUI client in the process that `session attach` started. */
        fun clientPids(): List<String> = run("pgrep -f '[h]erdr session attach $SESSION\$'; true").lines().filter { it.isNotBlank() }

        fun stopSession() {
            run("herdr session stop $SESSION >/dev/null 2>&1; herdr session delete $SESSION >/dev/null 2>&1; true")
        }
    }

    private companion object {
        const val SESSION = "motty-ci-sidebar"
    }
}
