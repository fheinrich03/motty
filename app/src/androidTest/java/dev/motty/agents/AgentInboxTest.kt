package dev.motty.agents

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.features.agents.Agent
import dev.motty.features.agents.AgentState
import dev.motty.features.agents.Ask
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import dev.motty.ssh.TofuHostKeyVerifier
import kotlinx.coroutines.runBlocking
import net.schmizz.sshj.SSHClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The inbox against a real host: CI runs motty-host for the sshd user on the runner. A Claude Code
 * PermissionRequest hook waits in one tmux pane (in front of a fake dialog, since the runner has no
 * Claude Code) and a finished agent sits in another. The test reads both into the inbox, allows the
 * request from the phone and checks that the hook printed the decision, then types a reply.
 */
@RunWith(AndroidJUnit4::class)
class AgentInboxTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun listsAgentsAllowsAnApprovalAndReplies() {
        val args = InstrumentationRegistry.getArguments()
        val sshHost = args.getString("sshHost")
        assumeTrue("no sshd configured", sshHost != null)
        val port = args.getString("sshPort")!!.toInt()
        val user = args.getString("sshUser")!!
        val password = args.getString("sshPassword")!!

        val dir = File(context.cacheDir, "inbox-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val knownHosts = KnownHostRepository(dir)
        val keys = SshKeyRepository(dir)
        val hosts = HostRepository(dir)
        val pair = SshKeys.generateEd25519("inbox-test@motty")

        // Allow the key, trust the host key, and start both agents' tmux sessions.
        SshConnector.connect(sshHost!!, port, user, SshAuth.Password(password), TofuHostKeyVerifier(knownHosts) { true }).use { client ->
            exec(client, "mkdir -p ~/.ssh && chmod 700 ~/.ssh && echo '${pair.publicKey}' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
            exec(client, "tmux kill-session -t $APPROVAL 2>/dev/null; tmux kill-session -t $DONE 2>/dev/null; rm -f $HOOK_OUT; true")
            exec(client, "tmux new-session -d -s $APPROVAL -x 100 -y 30 \"printf 'Do you want to proceed?\\n > 1. Yes\\n   2. No\\n'; sleep 600\"")
            exec(client, "tmux new-session -d -s $DONE -x 100 -y 30 cat")
        }
        val key = keys.add("inbox-test", pair.publicKey, pair.privateKey)
        val host = Host(name = "inbox-test", hostname = sshHost, port = port, username = user, auth = AuthMethod.KEY, keyId = key.id)
        hosts.save(host)
        val passwordHost = Host(name = "inbox-password", hostname = sshHost, port = port, username = user)
        hosts.save(passwordHost)
        val keyAuth = SshAuth.PrivateKey(pair.privateKey)
        val trusted = TofuHostKeyVerifier(knownHosts) { false }

        SshConnector.connect(sshHost, port, user, keyAuth, trusted).use { client ->
            // A finished Claude Code in the second session, and a permission request in the first,
            // whose hook keeps waiting in the background like it does under Claude Code.
            exec(client, hook(DONE, """{"session_id":"inbox-done","cwd":"/home/$user/notes","hook_event_name":"Stop","last_assistant_message":"Notes merged."}"""))
            exec(
                client,
                "setsid nohup sh -c ${quote(hook(APPROVAL, REQUEST) + " > $HOOK_OUT 2>&1")} </dev/null >/dev/null 2>&1 &",
            )
        }

        val inbox = LiveAgentSource.create(context, dir)
        val messages = mutableListOf<String>()
        inbox.notify = { messages += it }
        val waiting = waitForAgent(inbox, "an answerable approval") { (it.ask as? Ask.Approval)?.answerable == true && it.live?.requestId != null }
        assertEquals(AgentState.NEEDS_YOU, waiting.state)
        assertEquals(Ask.Approval("Bash", "make build", answerable = true), waiting.ask)
        assertEquals("opus-5-5", waiting.model)
        assertEquals("motty", waiting.project)
        assertEquals(APPROVAL, waiting.live!!.tmuxSession)
        val done = inbox.agents.single { it.live?.tmuxSession == DONE }
        assertEquals(AgentState.DONE, done.state)
        assertEquals("Notes merged.", done.lastReply)
        assertEquals("inbox-done", done.live!!.sessionId)
        // The password host cannot be asked in the background and says why.
        assertTrue(inbox.problems.map { it.hostId }.toString(), inbox.problems.any { it.hostId == passwordHost.id })

        // Allow from the phone: the waiting hook prints Claude Code's decision.
        runBlocking { inbox.decideNow(waiting.live!!, allow = true) }
        SshConnector.connect(sshHost, port, user, keyAuth, trusted).use { client ->
            waitFor("the hook's decision") { output(client, "cat $HOOK_OUT").contains("\"behavior\":\"allow\"") }
        }
        val allowed = waitForAgent(inbox, "the agent working again") { it.live?.tmuxSession == APPROVAL && it.ask == null }
        assertEquals(AgentState.WORKING, allowed.state)

        // A reply is typed into the agent's pane.
        runBlocking { inbox.sendNow(done.live!!, "hello from the inbox") }
        SshConnector.connect(sshHost, port, user, keyAuth, trusted).use { client ->
            waitFor("the reply in the pane") { output(client, "tmux capture-pane -p -t $DONE").contains("hello from the inbox") }
            exec(client, "tmux kill-session -t $APPROVAL; tmux kill-session -t $DONE; rm -f $HOOK_OUT")
        }
        assertTrue("unexpected messages: $messages", messages.isEmpty())
    }

    /** Runs motty-host's Claude hook with [stdin] as if inside [session]'s pane. */
    private fun hook(session: String, stdin: String) =
        "printf '%s' ${quote(stdin)} | TMUX=\"\$(tmux display-message -p -t $session '#{socket_path}'),1,0\" " +
            "TMUX_PANE=\"\$(tmux display-message -p -t $session '#{pane_id}')\" ~/.local/bin/motty-host hook claude"

    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    private fun waitForAgent(inbox: LiveAgentSource, what: String, match: (Agent) -> Boolean): Agent {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            runBlocking { inbox.refreshNow() }
            inbox.agents.firstOrNull(match)?.let { return it }
            Thread.sleep(300)
        }
        throw AssertionError("timed out waiting for $what; inbox: ${inbox.agents}, problems: ${inbox.problems}")
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("timed out waiting for $what")
            Thread.sleep(200)
        }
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
        val cmd = session.exec("{ $command; } 2>&1")
        val text = cmd.inputStream.readBytes().decodeToString()
        cmd.join(20, TimeUnit.SECONDS)
        text
    }

    private companion object {
        const val APPROVAL = "motty-inbox-approval"
        const val DONE = "motty-inbox-done"
        const val HOOK_OUT = "/tmp/motty-inbox-hook.out"
        const val REQUEST =
            """{"session_id":"inbox-approval","cwd":"/home/motty-test/motty","hook_event_name":"PermissionRequest","model":"claude-opus-5-5","tool_name":"Bash","tool_input":{"command":"make build"}}"""
    }
}
