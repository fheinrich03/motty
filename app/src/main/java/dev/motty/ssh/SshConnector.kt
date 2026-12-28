package dev.motty.ssh

import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.keepalive.KeepAliveRunner
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.verification.HostKeyVerifier

sealed interface SshAuth {
    class Password(val password: String) : SshAuth

    /** OpenSSH or PEM private key text without passphrase. */
    class PrivateKey(val privateKey: String) : SshAuth
}

/**
 * Opens authenticated SSH connections (sshj). Shared by the interactive shell ([SshTransport])
 * and anything that needs exec channels, such as tmux preflight or the mosh-server bootstrap.
 */
/** Disconnects, ignoring errors from a connection that is already broken. */
internal fun SSHClient.disconnectQuietly() {
    try {
        disconnect()
    } catch (_: Exception) {
        // Already gone.
    }
}

object SshConnector {
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val TIMEOUT_MS = 30_000
    private const val KEEPALIVE_SECONDS = 15

    // Unanswered keepalives before the connection counts as dead, so a silently dropped network
    // ends the session (and tmux re-attaches) after about a minute instead of never.
    private const val KEEPALIVE_MAX_MISSED = 4

    // Key exchange waits while the user checks an unknown host key in a dialog (the verifier
    // blocks), so it gets far longer than the usual timeout; the transport is set back afterwards.
    private const val KEX_TIMEOUT_MS = 10 * 60_000

    /** Connects and authenticates. Blocks; call off the main thread. The caller owns the client. */
    fun connect(hostname: String, port: Int, username: String, auth: SshAuth, verifier: HostKeyVerifier): SSHClient {
        val client = SSHClient(
            DefaultConfig().apply {
                timeoutMs = KEX_TIMEOUT_MS
                // Expects replies, unlike the default heartbeat, which only sends.
                keepAliveProvider = KeepAliveProvider.KEEP_ALIVE
            },
        )
        client.addHostKeyVerifier(verifier)
        client.connectTimeout = CONNECT_TIMEOUT_MS
        client.connection.timeoutMs = TIMEOUT_MS
        // The keepalive thread only starts in connect() if it is enabled by then.
        client.connection.keepAlive.keepAliveInterval = KEEPALIVE_SECONDS
        (client.connection.keepAlive as KeepAliveRunner).maxAliveCount = KEEPALIVE_MAX_MISSED
        try {
            client.connect(hostname, port)
            client.transport.timeoutMs = TIMEOUT_MS
            when (auth) {
                is SshAuth.Password -> client.authPassword(username, auth.password)
                is SshAuth.PrivateKey -> client.authPublickey(username, client.loadKeys(auth.privateKey, null, null))
            }
            return client
        } catch (e: Exception) {
            client.disconnectQuietly()
            throw e
        }
    }
}
