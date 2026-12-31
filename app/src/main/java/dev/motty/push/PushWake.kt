package dev.motty.push

import android.content.Context
import dev.motty.agents.LiveAgentSource
import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.TofuHostKeyVerifier

/**
 * Handles a wake signal for one host: shows a placeholder right away, then fetches the new events
 * over SSH (`motty-host events`) and replaces it with one notification per tmux session.
 *
 * Only key logins work in the background (passwords are never stored), and only with a host key
 * the user already trusted: nobody is there to confirm a new one.
 */
class PushWake(
    private val context: Context,
    private val hosts: HostRepository,
    private val keys: SshKeyRepository,
    private val knownHosts: KnownHostRepository,
    private val push: PushRepository,
) {
    sealed interface Result {
        data class Shown(val events: List<AgentEvent>) : Result

        data object NothingNew : Result

        data class Placeholder(val reason: String) : Result

        data object UnknownHost : Result
    }

    fun handle(hostId: String): Result {
        val host = hosts.all().firstOrNull { it.id == hostId } ?: return Result.UnknownHost
        AgentNotifier.showPlaceholder(context, host, "Checking ${host.label} ...", final = false)
        // Something changed on the host: an open inbox asks it again.
        LiveAgentSource.peek()?.refresh(listOf(host.id))
        val reason = fetchProblem(host) ?: return fetch(host)
        AgentNotifier.showPlaceholder(context, host, reason, final = true)
        return Result.Placeholder(reason)
    }

    /** Why events cannot be fetched in the background, or null if they can. */
    private fun fetchProblem(host: Host): String? = when {
        host.auth != AuthMethod.KEY -> "Tap to open. Use a key login for this host to see details here."
        host.keyId == null || keys.all().none { it.id == host.keyId } -> "Tap to open. The host's key was deleted."
        else -> null
    }

    private fun connect(host: Host) = SshConnector.connect(
        host.hostname,
        host.port,
        host.username,
        SshAuth.PrivateKey(checkNotNull(keys.privateKey(checkNotNull(host.keyId)))),
        TofuHostKeyVerifier(knownHosts) { false },
    )

    private fun fetch(host: Host): Result {
        val registration = push.get(host.id)
        return try {
            val events = connect(host).use { client ->
                HostHelper.events(client, registration?.helperPath, registration?.lastEventId)
            }
            if (events.isEmpty()) {
                AgentNotifier.cancelPlaceholder(context, host)
                return Result.NothingNew
            }
            push.update(host.id) { it.copy(lastEventId = events.last().id) }
            AgentNotifier.showEvents(context, host, events)
            Result.Shown(events)
        } catch (e: Exception) {
            val reason = "Tap to open. Could not fetch details: ${e.message ?: e.javaClass.simpleName}"
            AgentNotifier.showPlaceholder(context, host, reason, final = true)
            Result.Placeholder(reason)
        }
    }

    /**
     * The distributor gave a paired host a new endpoint: pair the new one and drop the old one,
     * so pushes keep coming. Password hosts are left to the push screen.
     */
    fun repair(hostId: String) {
        val host = hosts.all().firstOrNull { it.id == hostId } ?: return
        val registration = push.get(hostId) ?: return
        val endpoint = registration.endpoint ?: return
        if (registration.isPaired) return
        if (fetchProblem(host) != null) {
            push.update(hostId) { it.copy(error = "The push endpoint changed: enable push for this host again.") }
            return
        }
        try {
            connect(host).use { client ->
                val result = HostHelper.pair(client, endpoint, deviceName())
                registration.pairedEndpoint?.let { old -> runCatching { HostHelper.unpair(client, result.helperPath, old) } }
                push.update(hostId) { it.copy(pairedEndpoint = endpoint, helperPath = result.helperPath, error = null) }
            }
        } catch (e: Exception) {
            push.update(hostId) { it.copy(error = "Could not send the new push endpoint: ${e.message ?: e.javaClass.simpleName}") }
        }
    }

    companion object {
        /** How the phone is named in motty-host's config. */
        fun deviceName(): String = "motty on ${android.os.Build.MODEL}"

        fun create(context: Context): PushWake {
            val dir = context.applicationContext.filesDir
            return PushWake(context.applicationContext, HostRepository(dir), SshKeyRepository(dir), KnownHostRepository(dir), PushRepository.get(context))
        }
    }
}
