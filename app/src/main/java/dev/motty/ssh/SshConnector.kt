package dev.motty.ssh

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
    private const val KEEPALIVE_SECONDS = 30

    /** Connects and authenticates. Blocks; call off the main thread. The caller owns the client. */
    fun connect(hostname: String, port: Int, username: String, auth: SshAuth, verifier: HostKeyVerifier): SSHClient {
        val client = SSHClient(DefaultConfig())
        client.addHostKeyVerifier(verifier)
        client.connectTimeout = CONNECT_TIMEOUT_MS
        try {
            client.connect(hostname, port)
            when (auth) {
                is SshAuth.Password -> client.authPassword(username, auth.password)
                is SshAuth.PrivateKey -> client.authPublickey(username, client.loadKeys(auth.privateKey, null, null))
            }
            client.connection.keepAlive.keepAliveInterval = KEEPALIVE_SECONDS
            return client
        } catch (e: Exception) {
            client.disconnectQuietly()
            throw e
        }
    }
}
