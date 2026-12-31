package dev.motty.herdr

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.session.LinkState
import dev.motty.session.LiveSessionRecord
import dev.motty.session.LiveSessionStore
import dev.motty.session.MultiplexerPreflight
import dev.motty.session.SessionController
import dev.motty.session.SessionTarget
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.terminal.TerminalKey
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.TerminalSnapshot
import net.schmizz.sshj.common.IOUtils
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class HerdrSessionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun parsesPreflightOutput() {
        val output = "banner\nmotty-tmux /usr/bin/tmux\n1700000000 1 0 work\n" +
            "motty-herdr /usr/local/bin/herdr\n" +
            """{"sessions":[{"default":true,"name":"default","running":false},""" +
            """{"default":false,"name":"main","running":true},{"default":false,"name":"bad name","running":true}]}""" + "\n"
        val info = MultiplexerPreflight.parse(output)
        assertEquals("/usr/bin/tmux", info.tmux.tmuxPath)
        assertEquals(listOf("work"), info.tmux.sessions.map { it.name })
        assertEquals(HerdrInfo("/usr/local/bin/herdr", listOf(HerdrSession("main", emptyList()))), info.herdr)

        val missing = MultiplexerPreflight.parse("motty-tmux-missing\nmotty-herdr-missing\n")
        assertNull(missing.tmux.tmuxPath)
        assertEquals(HerdrInfo(null, emptyList()), missing.herdr)
        // herdr present but its list failed: still offered for new sessions.
        assertEquals(HerdrInfo("/opt/homebrew/bin/herdr", emptyList()), MultiplexerPreflight.parse("motty-herdr /opt/homebrew/bin/herdr\n").herdr)
    }

    @Test
    fun parsesWorkspaces() {
        val sessions = listOf(HerdrSession("default", emptyList()), HerdrSession("ops", emptyList()))
        val output = "motty-herdr-session default\n" +
            """{"id":"cli:workspace:list","result":{"type":"workspace_list","workspaces":[""" +
            """{"active_tab_id":"w1:t3","agent_status":"done","focused":true,"label":"site","number":1,"pane_count":3,"tab_count":3,"workspace_id":"w1"},""" +
            """{"agent_status":"idle","focused":false,"label":"","number":2,"tab_count":1,"workspace_id":"wJ"},""" +
            """{"focused":false,"label":"evil","workspace_id":"w1'; rm"}]}}""" + "\n\n" +
            "motty-herdr-session ops\n\n"
        val parsed = HerdrPreflight.parseWorkspaces(output, sessions)
        assertEquals(
            listOf(HerdrWorkspace("w1", "site", focused = true, tabs = 3, agentStatus = "done"), HerdrWorkspace("wJ", "wJ", focused = false, tabs = 1, agentStatus = "idle")),
            parsed[0].workspaces,
        )
        assertEquals(HerdrSession("ops", emptyList()), parsed[1])
        assertEquals(
            "sh -c '${MultiplexerPreflight.SEARCH_PATH} h=\$(command -v herdr) || exit 0; for n in default ops; do " +
                "echo \"motty-herdr-session \$n\"; \"\$h\" --session \"\$n\" workspace list 2>/dev/null; echo; done'",
            HerdrPreflight.workspacesCommand(listOf("default", "ops")),
        )
        // Scripts are typed under the user's login shell, fish included: no quote or backslash inside.
        for (command in listOf(MultiplexerPreflight.COMMAND, HerdrPreflight.workspacesCommand(listOf("a")))) {
            val script = command.removePrefix("sh -c '").removeSuffix("'")
            assertFalse(script, script.contains('\'') || script.contains('\\'))
        }
    }

    @Test
    fun buildsAttachCommandsAndValidates() {
        assertEquals(" exec '/usr/bin/herdr' session attach 'main'\r", HerdrCommands.attach("/usr/bin/herdr", SessionTarget.Herdr("main")))
        assertEquals(
            " '/h' --session 'main' workspace focus 'w2' >/dev/null 2>&1; '/h' --session 'main' tab focus 'w2:t1' >/dev/null 2>&1; " +
                "'/h' --session 'main' agent focus 'w2:p3' >/dev/null 2>&1; exec '/h' session attach 'main'\r",
            HerdrCommands.attach("/h", SessionTarget.Herdr("main", workspace = "w2", tab = "w2:t1", pane = "w2:p3")),
        )
        assertTrue(SessionTarget.Herdr("my.session_1-x").isValid)
        assertTrue(SessionTarget.Herdr("default", workspace = "wJ", tab = "w11:t2").isValid)
        assertFalse(SessionTarget.Herdr("it's").isValid)
        assertFalse(SessionTarget.Herdr("..").isValid)
        assertFalse(SessionTarget.Herdr("a".repeat(65)).isValid)
        assertFalse(SessionTarget.Herdr("main", tab = "w1:t1; rm").isValid)
        assertEquals("my-new-session", HerdrCommands.newSessionName(" my new/session "))
        assertEquals(SessionTarget.Herdr("main"), SessionTarget.Herdr("main", workspace = "w1").withoutFocus())
    }

    @Test
    fun storesHerdrAndLegacyTmuxRecords() {
        val dir = File(context.cacheDir, "live-session-test").apply { deleteRecursively(); mkdirs() }
        val store = LiveSessionStore(dir)
        store.save(LiveSessionRecord("h1", SessionTarget.Herdr("main")))
        assertEquals(LiveSessionRecord("h1", SessionTarget.Herdr("main")), store.load())
        // Files written before herdr support keep working.
        File(dir, "live-session.json").writeText("""{"hostId":"h2","tmuxSession":"work"}""")
        assertEquals(LiveSessionRecord("h2", SessionTarget.Tmux("work")), store.load())
    }

    /**
     * Against the runner's sshd with herdr installed: preflight, picking a workspace (focused before
     * attaching), a dropped connection that re-attaches, a restart that restores the session, and a
     * new session that herdr starts on attach.
     */
    @Test
    fun picksReattachesAndRestoresHerdrSession() {
        val args = InstrumentationRegistry.getArguments()
        val hostname = args.getString("sshHost")
        assumeTrue("no sshd configured", hostname != null)
        val host = Host(
            name = "herdr-ci",
            hostname = hostname!!,
            port = args.getString("sshPort")!!.toInt(),
            username = args.getString("sshUser")!!,
            auth = AuthMethod.PASSWORD,
        )
        val password = args.getString("sshPassword")!!
        val shell = HostShell(host, password)
        assumeTrue("herdr is not installed on the test host", shell.run("command -v herdr").isNotBlank())
        HostRepository(context.filesDir).save(host)
        val store = LiveSessionStore(context.filesDir)
        store.clear()
        shell.stopSessions()

        try {
            // Preflight: herdr found, nothing running yet.
            val empty = shell.preflight()
            assertNotNull(empty.herdr.herdrPath)
            assertEquals(emptyList<HerdrSession>(), empty.herdr.sessions)

            // A headless server with two workspaces.
            shell.run("setsid -f herdr --session $SESSION server >/dev/null 2>&1 </dev/null")
            awaitHost("herdr server") { shell.run("herdr --session $SESSION workspace list 2>/dev/null").contains("workspace_list") }
            shell.run("herdr --session $SESSION workspace create --label ci-one --no-focus")
            shell.run("herdr --session $SESSION workspace create --label ci-two --no-focus")
            val found = shell.preflight().herdr.sessions.single()
            assertEquals(SESSION, found.name)
            val second = found.workspaces.single { it.label == "ci-two" }
            assertFalse(second.focused)

            // Connect and pick the second workspace: herdr focuses it, then the client attaches.
            val controller = onMain { SessionController(context) }
            onMain { controller.connect(host) }
            await(controller) { controller.passwordPrompt != null }
            onMain { controller.answerPassword(password) }
            await(controller) { controller.picker != null }
            val offered = controller.picker!!.herdr!!.single { it.name == SESSION }
            assertTrue(offered.workspaces.any { it.id == second.id })
            onMain { controller.answerPicker(SessionTarget.Herdr(SESSION, workspace = second.id)) }
            await(controller) { shell.clientPids(SESSION).size == 1 }
            assertTrue(shell.focusedWorkspace() == second.id)
            assertEquals(SessionTarget.Herdr(SESSION), controller.target)
            assertEquals(LiveSessionRecord(host.id, SessionTarget.Herdr(SESSION)), store.load())
            val firstClient = shell.clientPids(SESSION).single()

            // The network drops: the same terminal re-attaches the same herdr session.
            val terminal = checkNotNull(controller.session)
            onMain { controller.breakConnectionForTest() }
            await(controller, 60_000) {
                val pids = shell.clientPids(SESSION)
                controller.state == LinkState.CONNECTED && pids.size == 1 && pids[0] != firstClient
            }
            assertTrue(controller.session === terminal)
            assertEquals(SessionTarget.Herdr(SESSION), controller.target)

            // The app is killed and opened again: it attaches the same session without the picker.
            onMain { controller.shutdownForTest() }
            assertEquals(LiveSessionRecord(host.id, SessionTarget.Herdr(SESSION)), store.load())
            val restored = onMain { SessionController(context) }
            onMain { restored.restore() }
            await(restored) { restored.passwordPrompt != null }
            onMain { restored.answerPassword(password) }
            await(restored) { restored.state == LinkState.CONNECTED && shell.clientPids(SESSION).size == 1 }
            assertNull(restored.picker)
            assertEquals(SessionTarget.Herdr(SESSION), restored.target)

            // A deep link to a session that does not exist yet: herdr starts it on attach.
            onMain { restored.connect(host, SessionTarget.Herdr(NEW_SESSION)) }
            await(restored) { restored.passwordPrompt != null }
            onMain { restored.answerPassword(password) }
            await(restored) { shell.clientPids(NEW_SESSION).size == 1 }
            assertTrue(shell.preflight().herdr.sessions.any { it.name == NEW_SESSION })

            // Closing on purpose forgets the session; herdr keeps running on the host.
            onMain { restored.disconnect() }
            assertNull(store.load())
            onMain { restored.shutdownForTest() }
        } finally {
            shell.stopSessions()
        }
    }

    /**
     * herdr narrower than 64 columns shows a switch button top right instead of its sidebar.
     * Tapping it opens the switcher, tapping a workspace there focuses that workspace.
     */
    @Test
    fun tapsHerdrSwitchButtonAndWorkspace() {
        val args = InstrumentationRegistry.getArguments()
        val hostname = args.getString("sshHost")
        assumeTrue("no sshd configured", hostname != null)
        val host = Host(
            name = "herdr-ci",
            hostname = hostname!!,
            port = args.getString("sshPort")!!.toInt(),
            username = args.getString("sshUser")!!,
            auth = AuthMethod.PASSWORD,
        )
        val password = args.getString("sshPassword")!!
        val shell = HostShell(host, password)
        assumeTrue("herdr is not installed on the test host", shell.run("command -v herdr").isNotBlank())
        LiveSessionStore(context.filesDir).clear()
        shell.stopSessions()

        try {
            shell.run("setsid -f herdr --session $TAP_SESSION server >/dev/null 2>&1 </dev/null")
            awaitHost("herdr server") {
                shell.run("herdr --session $TAP_SESSION workspace list 2>/dev/null").contains("workspace_list")
            }
            shell.run("herdr --session $TAP_SESSION workspace create --label ci-one --no-focus")
            shell.run("herdr --session $TAP_SESSION workspace create --label ci-two --no-focus")
            val workspaces = shell.preflight().herdr.sessions.single { it.name == TAP_SESSION }.workspaces
            val first = workspaces.single { it.label == "ci-one" }
            val second = workspaces.single { it.label == "ci-two" }

            val controller = onMain { SessionController(context) }
            onMain { controller.connect(host, SessionTarget.Herdr(TAP_SESSION, workspace = first.id)) }
            await(controller) { controller.passwordPrompt != null }
            onMain { controller.answerPassword(password) }
            await(controller) { shell.clientPids(TAP_SESSION).size == 1 }
            assertEquals(first.id, shell.focusedWorkspace(TAP_SESSION))

            // A phone in portrait: 44 columns, herdr's mobile layout.
            val terminal = checkNotNull(controller.session)
            terminal.resize(44, 20, CELL_WIDTH, CELL_HEIGHT)
            awaitScreen(controller, terminal, "the switch button") { rows ->
                terminal.terminal.mouseTracking() && rows.any { it.contains("switch") }
            }
            closeHerdrOverlays(controller, terminal)
            val header = screenRows(terminal)
            val switchRow = header.indexOfFirst { it.contains("switch") }
            tapCell(terminal, header[switchRow].indexOf("switch"), switchRow)

            awaitScreen(controller, terminal, "the switcher") { rows ->
                val spaces = rows.indexOfFirst { it.contains("spaces") }
                spaces >= 0 && rows.drop(spaces).any { it.contains("ci-two") }
            }
            val switcher = screenRows(terminal)
            val spaces = switcher.indexOfFirst { it.contains("spaces") }
            val workspaceRow = (spaces until switcher.size).first { switcher[it].contains("ci-two") }
            tapCell(terminal, switcher[workspaceRow].indexOf("ci-two"), workspaceRow)

            awaitScreen(controller, terminal, "ci-two to be focused") { shell.focusedWorkspace(TAP_SESSION) == second.id }
            onMain { controller.disconnect() }
            onMain { controller.shutdownForTest() }
        } finally {
            shell.stopSessions()
        }
    }

    /**
     * herdr's first-run welcome screen and the integrations page it opens are modal and swallow
     * clicks: Enter continues, Esc closes. The shell in the pane draws no box, herdr's overlays do.
     */
    private fun closeHerdrOverlays(controller: SessionController, terminal: TerminalSession) {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(1000)
            val rows = screenRows(terminal)
            if (rows.none { it.contains('┌') }) return
            terminal.sendKey(if (rows.any { it.contains("continue") }) TerminalKey.ENTER else TerminalKey.ESCAPE)
        }
        val screen = screenRows(terminal).joinToString("\n")
        throw AssertionError("herdr overlay did not close; state ${controller.state}, screen:\n$screen")
    }

    private fun tapCell(terminal: TerminalSession, col: Int, row: Int) {
        assertTrue("tap at $col,$row sent no click", terminal.tap((col + 0.5f) * CELL_WIDTH, (row + 0.5f) * CELL_HEIGHT))
    }

    /** The visible grid, one character per cell. */
    private fun screenRows(terminal: TerminalSession): List<String> {
        val snapshot = TerminalSnapshot()
        terminal.terminal.snapshot(snapshot)
        return (0 until snapshot.rows).map { row ->
            String(
                CharArray(snapshot.cols) { col ->
                    val codepoint = snapshot.codepoint(row * snapshot.cols + col)
                    when {
                        codepoint == 0 -> ' '
                        Character.isBmpCodePoint(codepoint) -> codepoint.toChar()
                        else -> '?'
                    }
                },
            )
        }
    }

    private fun awaitScreen(
        controller: SessionController,
        terminal: TerminalSession,
        what: String,
        condition: (List<String>) -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            if (condition(screenRows(terminal))) return
            Thread.sleep(250)
        }
        val screen = screenRows(terminal).joinToString("\n")
        throw AssertionError("timed out waiting for $what; state ${controller.state}, screen:\n$screen")
    }

    /** Runs commands on the test host over separate SSH connections. */
    private inner class HostShell(private val host: Host, private val password: String) {
        private val knownHosts = KnownHostRepository(File(context.cacheDir, "herdr-test").apply { mkdirs() })

        fun <T> withClient(block: (net.schmizz.sshj.SSHClient) -> T): T {
            val verifier = TofuHostKeyVerifier(knownHosts) { true }
            return SshConnector.connect(host.hostname, host.port, host.username, SshAuth.Password(password), verifier).use(block)
        }

        fun run(command: String): String = withClient { client ->
            client.startSession().use { session ->
                val exec = session.exec(command)
                exec.join(20, TimeUnit.SECONDS)
                IOUtils.readFully(exec.inputStream).toString(Charsets.UTF_8.name())
            }
        }

        fun preflight() = withClient { MultiplexerPreflight.withHerdrWorkspaces(it, MultiplexerPreflight.run(it)) }

        /** herdr runs the TUI client in the process that `session attach` started. */
        fun clientPids(session: String): List<String> =
            run("pgrep -f '[h]erdr session attach $session\$'; true").lines().filter { it.isNotBlank() }

        fun focusedWorkspace(session: String = SESSION): String? {
            val json = JSONObject(run("herdr --session $session workspace list"))
            val workspaces = json.getJSONObject("result").getJSONArray("workspaces")
            return (0 until workspaces.length()).map { workspaces.getJSONObject(it) }
                .firstOrNull { it.optBoolean("focused") }?.optString("workspace_id")
        }

        fun stopSessions() {
            for (session in listOf(SESSION, NEW_SESSION, TAP_SESSION)) {
                run("herdr session stop $session >/dev/null 2>&1; herdr session delete $session >/dev/null 2>&1; true")
            }
        }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun awaitHost(what: String, timeoutMs: Long = 30_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(500)
        }
        throw AssertionError("timed out waiting for $what")
    }

    /** Waits for [condition], trusting the test host's key if the controller asks. */
    private fun await(controller: SessionController, timeoutMs: Long = 30_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (controller.hostKeyPrompt != null) onMain { controller.answerHostKey(true) }
            if (condition()) return
            Thread.sleep(250)
        }
        throw AssertionError("timed out; state ${controller.state}, target ${controller.target}")
    }

    private companion object {
        const val SESSION = "motty-herdr-ci"
        const val NEW_SESSION = "motty-herdr-new"
        const val TAP_SESSION = "motty-herdr-tap"
        const val CELL_WIDTH = 10
        const val CELL_HEIGHT = 20
    }
}
