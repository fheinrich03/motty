package dev.motty.pair

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.push.HostHelper
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.TofuHostKeyVerifier
import net.schmizz.sshj.SSHClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * QR pairing against a real sshd: CI installs motty-host for the ssh user. The test runs
 * `motty-host pair --text` in tmux on the runner, pairs with the printed code as if it was
 * scanned, and types y into that tmux pane like the user at the computer.
 */
@RunWith(AndroidJUnit4::class)
class QrPairingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val args = InstrumentationRegistry.getArguments()
    private lateinit var sshHost: String
    private var port = 0
    private lateinit var user: String
    private lateinit var dir: File
    private lateinit var admin: SSHClient

    @Before
    fun setUp() {
        val host = args.getString("sshHost")
        assumeTrue("no sshd configured", host != null)
        sshHost = host!!
        port = args.getString("sshPort")!!.toInt()
        user = args.getString("sshUser")!!
        dir = File(context.cacheDir, "pair-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val adminKnownHosts = KnownHostRepository(File(dir, "admin").apply { mkdirs() })
        admin = SshConnector.connect(sshHost, port, user, SshAuth.Password(args.getString("sshPassword")!!), TofuHostKeyVerifier(adminKnownHosts) { true })
    }

    @After
    fun tearDown() {
        if (!::admin.isInitialized) return
        output("tmux kill-session -t $SESSION 2>/dev/null; true")
        admin.close()
    }

    @Test
    fun pairsOnceConfirmedAtTheHostAndLogsInWithItsOwnKey() {
        val code = startPair("--ttl 2m")
        val knownHosts = KnownHostRepository(dir)
        val keys = SshKeyRepository(dir)
        val hosts = HostRepository(dir)
        val fingerprint = AtomicReference<String>()
        val result = AtomicReference<Result<Host>>()
        val pairing = thread {
            result.set(runCatching { QrPairing(hosts, keys, knownHosts).pair(code, "motty pair-test", now()) { fingerprint.set(it) } })
        }

        waitFor("the confirmation prompt") { screen().contains("Accept? [y/N]") }
        waitFor("the waiting callback") { fingerprint.get() != null }
        // The host shows the fingerprint motty shows.
        assertTrue("host screen:\n${screen()}", screen().contains(fingerprint.get()))
        output("tmux send-keys -t $SESSION y Enter")
        pairing.join(60_000)
        val host = result.get()!!.getOrThrow()

        assertEquals(sshHost, host.hostname)
        assertEquals(port, host.port)
        assertEquals(user, host.username)
        assertEquals(AuthMethod.KEY, host.auth)
        assertEquals(listOf(host), hosts.all())
        val pinned = knownHosts.find(KnownHostRepository.address(sshHost, port))
        assertNotNull(pinned)
        assertEquals(code.hostKeyFingerprint, pinned!!.fingerprint)
        waitFor("pair to finish") { screen().contains("Added the phone's key") }

        // A normal key host now: logs in without asking about the host key.
        val privateKey = keys.privateKey(host.keyId!!)!!
        val authorized = SshConnector.connect(sshHost, port, user, SshAuth.PrivateKey(privateKey), TofuHostKeyVerifier(knownHosts) { false }).use {
            output(it, "cat ~/.ssh/authorized_keys")
        }
        assertFalse("throwaway key left:\n$authorized", authorized.contains("motty-host-pair:"))
        val publicKey = keys.all().single { it.id == host.keyId }.publicKey
        assertTrue(authorized.contains(publicKey.split(' ')[1] + " motty-pair-test@motty"))

        // The code works only once.
        val again = runCatching { QrPairing(HostRepository(dir), SshKeyRepository(dir), KnownHostRepository(dir)).pair(code, "again", now()) {} }
        assertTrue("second use: $again", again.exceptionOrNull() is PairingException)
        assertEquals(1, keys.all().size)
    }

    @Test
    fun refusesAnExpiredCode() {
        val code = startPair("--ttl 2s")
        waitFor("the code to expire") { screen().contains("expired before a phone used it") }
        val result = runCatching { QrPairing(HostRepository(dir), SshKeyRepository(dir), KnownHostRepository(dir)).pair(code, "late", now()) {} }
        val error = result.exceptionOrNull()
        assertTrue("result: $result", error is PairingException)
        assertTrue(error!!.message, error.message!!.contains("Run motty-host pair again"))
        assertTrue(HostRepository(dir).all().isEmpty())
    }

    /** Starts `motty-host pair` in a tmux session on the host and returns the code it prints. */
    private fun startPair(flags: String): PairingCode {
        val pair = "\$HOME/.local/bin/motty-host pair --text --address $sshHost --port $port $flags; sleep 120"
        output("tmux kill-session -t $SESSION 2>/dev/null; tmux new-session -d -s $SESSION -x 300 -y 80 ${HostHelper.quote(pair)}")
        var code: PairingCode? = null
        waitFor("the pairing code") {
            code = CODE.find(screen())?.value?.let(PairingCode::parse)
            code != null
        }
        return code!!
    }

    private fun screen(): String = output("tmux capture-pane -p -J -S - -t $SESSION")

    private fun output(command: String): String = output(admin, command)

    private fun output(client: SSHClient, command: String): String = client.startSession().use { session ->
        val cmd = session.exec(command)
        val out = cmd.inputStream.readBytes().decodeToString()
        cmd.join(10, TimeUnit.SECONDS)
        out
    }

    private fun now() = System.currentTimeMillis() / 1000

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(300)
        }
        throw AssertionError("timed out waiting for $what; host screen:\n${screen()}")
    }

    private companion object {
        const val SESSION = "motty-pair-test"
        val CODE = Regex("""motty://pair\?\S+""")
    }
}
