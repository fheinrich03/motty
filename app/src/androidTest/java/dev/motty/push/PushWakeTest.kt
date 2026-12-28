package dev.motty.push

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.net.Uri
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import dev.motty.ssh.TofuHostKeyVerifier
import net.schmizz.sshj.SSHClient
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
 * The phone half of agent push against a real host: CI installs motty-host for the sshd user on
 * the runner. The test pairs a (dummy) endpoint, lets a Claude Code Stop hook fire inside tmux,
 * then handles a wake signal the way the UnifiedPush service does and checks the notification.
 */
@RunWith(AndroidJUnit4::class)
class PushWakeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun wakeFetchesTheEventOverSshAndOpensItsTmuxSession() {
        val args = InstrumentationRegistry.getArguments()
        val sshHost = args.getString("sshHost")
        assumeTrue("no sshd configured", sshHost != null)
        val port = args.getString("sshPort")!!.toInt()
        val user = args.getString("sshUser")!!
        val password = args.getString("sshPassword")!!
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }

        val dir = File(context.cacheDir, "push-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val knownHosts = KnownHostRepository(dir)
        val keys = SshKeyRepository(dir)
        val hosts = HostRepository(dir)
        val push = PushRepository(dir)
        val pair = SshKeys.generateEd25519("push-test@motty")

        // Allow the key (the background fetch only uses keys) and start the agent's tmux session.
        SshConnector.connect(sshHost!!, port, user, SshAuth.Password(password), TofuHostKeyVerifier(knownHosts) { true }).use { client ->
            exec(client, "mkdir -p ~/.ssh && chmod 700 ~/.ssh && echo '${pair.publicKey}' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
            exec(client, "tmux kill-session -t $SESSION 2>/dev/null; tmux new-session -d -s $SESSION")
        }
        val key = keys.add("push-test", pair.publicKey, pair.privateKey)
        val host = Host(name = "push-test", hostname = sshHost, port = port, username = user, auth = AuthMethod.KEY, keyId = key.id)
        hosts.save(host)

        // Pair as the push screen does, with an endpoint nobody listens on.
        val endpoint = "http://127.0.0.1:9/upMottyPushTest"
        val keyAuth = SshAuth.PrivateKey(pair.privateKey)
        val trusted = TofuHostKeyVerifier(knownHosts) { false }
        val helperPath = SshConnector.connect(sshHost, port, user, keyAuth, trusted).use { client ->
            val result = HostHelper.pair(client, endpoint, "push-test")
            assertTrue("helper path ${result.helperPath}", result.helperPath.endsWith("/motty-host"))
            push.update(host.id) {
                it.copy(endpoint = endpoint, pairedEndpoint = endpoint, helperPath = result.helperPath, lastEventId = result.lastEventId)
            }

            // Claude Code finishes inside tmux: run its Stop hook with the pane's environment.
            val stdin = """{"session_id":"push-test","cwd":"/home/$user/motty","hook_event_name":"Stop","last_assistant_message":"$MESSAGE"}"""
            exec(
                client,
                "printf '%s' '$stdin' | TMUX=\"\$(tmux display-message -p -t $SESSION '#{socket_path}'),1,0\" " +
                    "TMUX_PANE=\"\$(tmux display-message -p -t $SESSION '#{pane_id}')\" ${HostHelper.quote(result.helperPath)} hook claude",
            )
            result.helperPath
        }
        assertTrue(push.get(host.id)!!.isPaired)

        val wake = PushWake(context, hosts, keys, knownHosts, push)
        val result = wake.handle(host.id)
        if (result !is PushWake.Result.Shown) {
            val log = SshConnector.connect(sshHost, port, user, keyAuth, trusted).use { client ->
                output(client, "cat ~/.local/state/motty-host/hook.log; tmux ls")
            }
            throw AssertionError("result: $result; host side:\n$log")
        }
        val events = result.events
        assertEquals(1, events.size)
        val event = events.single()
        assertEquals("claude", event.agent)
        assertEquals("task_complete", event.category)
        assertEquals(SESSION, event.tmuxSession)
        assertEquals("motty", event.project)
        assertEquals(MESSAGE, event.message)
        assertEquals(event.id, push.get(host.id)!!.lastEventId)

        // The notification service posts asynchronously.
        val manager = context.getSystemService(NotificationManager::class.java)
        val sessionTag = AgentNotifier.sessionTag(host, SESSION)
        val placeholderTag = AgentNotifier.placeholderTag(host)
        waitFor("session notification and no placeholder") {
            manager.activeNotifications.any { it.tag == sessionTag } && manager.activeNotifications.none { it.tag == placeholderTag }
        }
        val shown = manager.activeNotifications.filter { it.tag == sessionTag }
        assertEquals(1, shown.size)
        val extras = shown.single().notification.extras
        assertEquals("Claude Code finished", extras.getString(Notification.EXTRA_TITLE))
        assertEquals(MESSAGE, extras.getCharSequence(Notification.EXTRA_TEXT).toString())

        // The notification's link opens this host and tmux session.
        val link = AgentNotifier.deepLink(host.id, SESSION)
        assertEquals("motty://connect?host=${host.id}&tmux=$SESSION", link.toString())

        // A repeated wake finds nothing new and shows nothing.
        assertEquals(PushWake.Result.NothingNew, wake.handle(host.id))
        waitFor("placeholder gone") { manager.activeNotifications.none { it.tag == placeholderTag } }

        SshConnector.connect(sshHost, port, user, keyAuth, trusted).use { client ->
            HostHelper.unpair(client, helperPath, endpoint)
            exec(client, "tmux kill-session -t $SESSION")
        }
        manager.cancelAll()
    }

    /** The path from the push service: expedited work that runs PushWake (here for an unknown host). */
    @Test
    fun wakeWorkerRuns() {
        val hostId = "no-such-host-${System.nanoTime()}"
        WakeWorker.enqueue(context, hostId)
        val workManager = WorkManager.getInstance(context)
        val deadline = System.currentTimeMillis() + 30_000
        var state: WorkInfo.State? = null
        while (System.currentTimeMillis() < deadline) {
            state = workManager.getWorkInfosForUniqueWork(WakeWorker.workName(hostId, repair = false)).get().singleOrNull()?.state
            if (state?.isFinished == true) break
            Thread.sleep(200)
        }
        assertEquals(WorkInfo.State.SUCCEEDED, state)
    }

    @Test
    fun deepLinkEncodesSessionNames() {
        val link = AgentNotifier.deepLink("host-1", "my work/2")
        val parsed = Uri.parse(link.toString())
        assertEquals("motty", parsed.scheme)
        assertEquals("connect", parsed.host)
        assertEquals("host-1", parsed.getQueryParameter("host"))
        assertEquals("my work/2", parsed.getQueryParameter("tmux"))
        assertNull(Uri.parse(AgentNotifier.deepLink("host-1", null).toString()).getQueryParameter("tmux"))
    }

    @Test
    fun registrationsPersist() {
        val dir = File(context.cacheDir, "push-repo-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val repository = PushRepository(dir)
        repository.update("h1") { it.copy(endpoint = "https://ntfy.sh/upA?up=1") }
        assertFalse(repository.get("h1")!!.isPaired)
        repository.update("h1") { it.copy(pairedEndpoint = it.endpoint, helperPath = "/usr/local/bin/motty-host", lastEventId = "42") }
        val reloaded = PushRepository(dir).get("h1")!!
        assertTrue(reloaded.isPaired)
        assertEquals("/usr/local/bin/motty-host", reloaded.helperPath)
        assertEquals("42", reloaded.lastEventId)
        repository.remove("h1")
        assertNull(PushRepository(dir).get("h1"))
    }

    private fun exec(client: SSHClient, command: String) {
        client.startSession().use { session ->
            val cmd = session.exec(command)
            val error = cmd.errorStream.readBytes().decodeToString()
            cmd.join(20, TimeUnit.SECONDS)
            assertEquals("`$command` failed: $error", 0, cmd.exitStatus)
        }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("timed out waiting for $what")
            Thread.sleep(100)
        }
    }

    private fun output(client: SSHClient, command: String): String = client.startSession().use { session ->
        val cmd = session.exec("{ $command; } 2>&1")
        val text = cmd.inputStream.readBytes().decodeToString()
        cmd.join(20, TimeUnit.SECONDS)
        text
    }

    private companion object {
        const val SESSION = "motty-push-test"
        const val MESSAGE = "Refactor finished, all tests pass."
    }
}
