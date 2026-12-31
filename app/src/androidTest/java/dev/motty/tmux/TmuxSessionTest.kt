package dev.motty.tmux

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
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.TerminalSnapshot
import net.schmizz.sshj.common.IOUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class TmuxSessionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun parsesPreflightOutput() {
        val info = TmuxPreflight.parse(
            "Welcome to the host\nmotty-tmux /usr/bin/tmux\n1700000000 2 1 work\n1700000500 1 0 name with  spaces\nnot a session\n",
        )
        assertEquals("/usr/bin/tmux", info.tmuxPath)
        assertEquals(listOf("name with  spaces", "work"), info.sessions.map { it.name })
        assertEquals(TmuxSession("work", windows = 2, attached = 1, lastActivity = 1700000000), info.sessions[1])
        assertEquals(TmuxInfo(null, emptyList()), TmuxPreflight.parse("motty-tmux-missing\n"))
        assertEquals(TmuxInfo("/opt/homebrew/bin/tmux", emptyList()), TmuxPreflight.parse("motty-tmux /opt/homebrew/bin/tmux\n"))
    }

    @Test
    fun quotesNamesForEveryShell() {
        assertEquals("'a b'\\''c'", TmuxCommands.quote("a b'c"))
        assertEquals("'x'\\\\'y'", TmuxCommands.quote("x\\y"))
        assertEquals(" exec '/usr/bin/tmux' -u new -A -s 'work'\r", TmuxCommands.attach("/usr/bin/tmux", "work"))
        assertEquals("motty-2", TmuxCommands.newSessionName(" motty.2 "))
        assertFalse(TmuxCommands.isValidName("a\nb"))
        assertFalse(TmuxCommands.isValidName(" "))
    }

    /**
     * Against the runner's sshd (see SshConnectionTest): preflight, picker, attach, a dropped
     * connection that re-attaches the same tmux session, and a restart that restores it.
     */
    @Test
    fun picksReattachesAndRestoresTmuxSession() {
        val args = InstrumentationRegistry.getArguments()
        val hostname = args.getString("sshHost")
        assumeTrue("no sshd configured", hostname != null)
        val host = Host(
            name = "tmux-ci",
            hostname = hostname!!,
            port = args.getString("sshPort")!!.toInt(),
            username = args.getString("sshUser")!!,
            auth = AuthMethod.PASSWORD,
        )
        val password = args.getString("sshPassword")!!
        val shell = HostShell(host, password)
        HostRepository(context.filesDir).save(host)
        val store = LiveSessionStore(context.filesDir)
        store.clear()

        // Preflight: no server, then one session.
        shell.run("tmux kill-server; true")
        val empty = shell.preflight()
        assertNotNull(empty.tmuxPath)
        assertEquals(emptyList<TmuxSession>(), empty.sessions)
        // No config: the runner's PAM environment points XDG_CONFIG_HOME at an unreadable directory,
        // and tmux would open its config error in copy mode, which swallows typed input.
        shell.run("tmux -f /dev/null new -d -s motty-ci")
        val found = shell.preflight().sessions.single()
        assertEquals("motty-ci", found.name)
        assertEquals(1, found.windows)

        // Connect, pick the session from the picker.
        val controller = onMain { SessionController(context) }
        onMain { controller.connect(host) }
        await(controller) { controller.passwordPrompt != null }
        onMain { controller.answerPassword(password) }
        await(controller) { controller.picker != null }
        assertEquals(listOf("motty-ci"), controller.picker!!.tmux!!.map { it.name })
        onMain { controller.answerPicker(SessionTarget.Tmux("motty-ci")) }
        val terminal = checkNotNull(controller.session)
        awaitScreen(controller, terminal, "[motty-ci]")
        terminal.typeText("echo mark-\$((6*7))\n")
        awaitScreen(controller, terminal, "mark-42")
        assertEquals(LiveSessionRecord(host.id, SessionTarget.Tmux("motty-ci")), store.load())
        val firstClient = shell.clientPids("motty-ci").single()

        // The network drops: the same terminal re-attaches the same tmux session.
        onMain { controller.breakConnectionForTest() }
        await(controller, 60_000) {
            val pids = shell.clientPids("motty-ci")
            controller.state == LinkState.CONNECTED && pids.size == 1 && pids[0] != firstClient
        }
        assertTrue(controller.session === terminal)
        assertEquals("motty-ci", controller.tmuxSession)
        assertEquals(listOf("motty-ci"), shell.sessionNames())
        terminal.typeText("echo after-\$((1+1))\n")
        awaitScreen(controller, terminal, "after-2")

        // The app is killed and opened again: it attaches the same session without the picker.
        onMain { controller.shutdownForTest() }
        assertEquals(LiveSessionRecord(host.id, SessionTarget.Tmux("motty-ci")), store.load())
        val restored = onMain { SessionController(context) }
        onMain { restored.restore() }
        await(restored) { restored.passwordPrompt != null }
        onMain { restored.answerPassword(password) }
        await(restored) { restored.state == LinkState.CONNECTED }
        assertNull(restored.picker)
        assertEquals("motty-ci", restored.tmuxSession)
        val restoredTerminal = checkNotNull(restored.session)
        awaitScreen(restored, restoredTerminal, "[motty-ci]")
        restoredTerminal.typeText("echo restored-\$((2+3))\n")
        awaitScreen(restored, restoredTerminal, "restored-5")
        assertEquals(listOf("motty-ci"), shell.sessionNames())

        // A hostile name from a deep link reaches tmux as one literal word.
        val hostile = "it's \$(echo pwned)"
        onMain { restored.connect(host, SessionTarget.Tmux(hostile)) }
        await(restored) { restored.passwordPrompt != null }
        onMain { restored.answerPassword(password) }
        await(restored) { shell.sessionNames().contains(hostile) }
        assertEquals(listOf(hostile, "motty-ci").sorted(), shell.sessionNames().sorted())

        // Closing on purpose forgets the session.
        onMain { restored.disconnect() }
        assertNull(store.load())
        onMain { restored.shutdownForTest() }
        shell.run("tmux kill-server; true")
    }

    /** Runs commands on the test host over separate SSH connections. */
    private inner class HostShell(private val host: Host, private val password: String) {
        private val knownHosts = KnownHostRepository(File(context.cacheDir, "tmux-test").apply { mkdirs() })

        fun <T> withClient(block: (net.schmizz.sshj.SSHClient) -> T): T {
            val verifier = TofuHostKeyVerifier(knownHosts) { true }
            return SshConnector.connect(host.hostname, host.port, host.username, SshAuth.Password(password), verifier).use(block)
        }

        fun run(command: String): String = withClient { client ->
            client.startSession().use { session ->
                val exec = session.exec(command)
                exec.join(15, TimeUnit.SECONDS)
                IOUtils.readFully(exec.inputStream).toString(Charsets.UTF_8.name())
            }
        }

        fun preflight(): TmuxInfo = withClient { MultiplexerPreflight.run(it).tmux }

        fun sessionNames(): List<String> = run("tmux ls -F '#{session_name}' 2>/dev/null; true").lines().filter { it.isNotEmpty() }

        fun clientPids(session: String): List<String> =
            run("tmux list-clients -t '=$session' -F '#{client_pid}' 2>/dev/null; true").lines().filter { it.isNotEmpty() }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    /** Waits for [condition], trusting the test host's key if the controller asks. */
    private fun await(controller: SessionController, timeoutMs: Long = 30_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (controller.hostKeyPrompt != null) onMain { controller.answerHostKey(true) }
            if (condition()) return
            Thread.sleep(250)
        }
        val screen = controller.session?.let { screenText(it) }.orEmpty()
        throw AssertionError("timed out; state ${controller.state}, screen:\n$screen")
    }

    private fun awaitScreen(controller: SessionController, terminal: TerminalSession, text: String) {
        await(controller) { screenText(terminal).contains(text) }
        assertNotEquals(LinkState.OFFLINE, controller.state)
    }

    private fun screenText(session: TerminalSession): String {
        val snapshot = TerminalSnapshot()
        session.terminal.snapshot(snapshot)
        val text = StringBuilder()
        for (row in 0 until snapshot.rows) {
            for (col in 0 until snapshot.cols) {
                val codepoint = snapshot.codepoint(row * snapshot.cols + col)
                text.appendCodePoint(if (codepoint == 0) ' '.code else codepoint)
            }
            text.append('\n')
        }
        return text.toString()
    }
}
