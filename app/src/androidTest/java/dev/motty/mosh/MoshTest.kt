package dev.motty.mosh

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.KnownHostRepository
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.TofuHostKeyVerifier
import dev.motty.terminal.TerminalSession
import dev.motty.terminal.TerminalSnapshot
import net.schmizz.sshj.SSHClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * mosh-client runs from the APK, and a Mosh session works end to end. The session tests need the
 * sshd that CI starts on the runner (with mosh-server installed); without it they are skipped.
 */
@RunWith(AndroidJUnit4::class)
class MoshTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun parsesMoshConnect() {
        val output = "\r\nMOSH CONNECT 60001 4NeCCgvZFe2RnPgrcU1PQw\r\n\r\nmosh-server (mosh 1.4.0)\r\n"
        assertEquals(60001 to "4NeCCgvZFe2RnPgrcU1PQw", MoshBootstrap.parseConnect(output))
        assertNull(MoshBootstrap.parseConnect("MOSH CONNECT 60001 short\n"))
        assertNull(MoshBootstrap.parseConnect("sh: mosh-server: not found\n"))
    }

    @Test
    fun quotesTheRemoteCommand() {
        // With echo as the "server", a real shell shows the words mosh-server would get.
        val command = MoshBootstrap.remoteCommand(server = "echo", command = listOf("tmux", "new", "-A", "-s", "my session; ls *"))
        val process = ProcessBuilder("/system/bin/sh", "-c", command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        assertEquals(0, process.waitFor())
        assertEquals("new -s -c 256 -l LANG=en_US.UTF-8 -- tmux new -A -s my session; ls *", output)
    }

    @Test
    fun clientIsPackagedAndRuns() {
        val path = MoshTransport.clientPath(context)
        assertTrue("$path should be executable", File(path).canExecute())
        val process = PtyProcess.start(path, listOf("mosh-client", "--version"), mapOf("PATH" to "/system/bin"), 80, 24)
        val output = ByteArrayOutputStream()
        process.input.copyTo(output)
        val text = output.toString(Charsets.UTF_8.name())
        assertTrue(text, text.contains("mosh 1.4.0"))
        assertEquals(0, process.awaitExit(10_000))
    }

    @Test
    fun clientStartsInPtyAndTerminates() {
        val terminfo = MoshTransport.installTerminfo(context)
        assertTrue(File(terminfo, "x/xterm-256color").isFile)

        // No server listens there; mosh-client keeps trying until it is told to stop.
        val transport = MoshTransport.connect(context, MoshConnect("127.0.0.1", 9, "AAAAAAAAAAAAAAAAAAAAAA"), 80, 24)
        transport.resize(100, 30, 1000, 600)
        Thread.sleep(500)
        transport.close()
        val drained = Thread { transport.input.copyTo(ByteArrayOutputStream()) }.apply { start() }
        drained.join(15_000)
        assertTrue("mosh-client should end after close()", !drained.isAlive)
    }

    @Test
    fun childKilledFromOutsideReadsAsError() {
        val process = PtyProcess.start("/system/bin/sh", listOf("sh", "-c", "sleep 30"), mapOf("PATH" to "/system/bin"), 80, 24)
        process.signal(9)
        try {
            process.input.copyTo(ByteArrayOutputStream())
            fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("process killed by signal 9", e.message)
        }
        process.terminate()
    }

    @Test
    fun reportsMissingMoshServer() {
        val client = sshClient()
        try {
            MoshBootstrap.start(client, server = "motty-no-such-mosh-server")
            fail("expected MoshServerMissingException")
        } catch (e: MoshServerMissingException) {
            assertTrue(e.message.orEmpty(), e.message.orEmpty().contains("mosh-server was not found"))
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun runsAShellOverMosh() {
        val client = sshClient()
        TerminalSession().use { terminal ->
            val transport = MoshTransport.start(context, client, terminal.cols, terminal.rows)
            assertTrue("SSH should be closed after the bootstrap", !client.isConnected)
            terminal.attach(transport) {}
            val screen = waitForScreen(terminal, "motty-mosh-42") { terminal.typeText("echo motty-mosh-\$((40+2))\n") }
            assertTrue("screen was:\n$screen", screen.contains("motty-mosh-42"))
        }
    }

    private fun sshClient(): SSHClient {
        val args = InstrumentationRegistry.getArguments()
        val host = args.getString("sshHost")
        assumeTrue("no sshd configured", host != null)
        val dir = File(context.cacheDir, "mosh-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val verifier = TofuHostKeyVerifier(KnownHostRepository(dir)) { true }
        return SshConnector.connect(
            host!!,
            args.getString("sshPort")!!.toInt(),
            args.getString("sshUser")!!,
            SshAuth.Password(args.getString("sshPassword")!!),
            verifier,
        )
    }

    /** Runs [type] once the screen shows anything, then waits up to 30 s for [text]. */
    private fun waitForScreen(session: TerminalSession, text: String, type: () -> Unit): String {
        val deadline = System.currentTimeMillis() + 30_000
        var typed = false
        var screen = ""
        while (System.currentTimeMillis() < deadline) {
            screen = screenText(session)
            if (screen.contains(text)) break
            if (!typed && screen.isNotBlank()) {
                type()
                typed = true
            }
            Thread.sleep(200)
        }
        return screen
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
