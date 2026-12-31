package dev.motty.pair

import dev.motty.data.AuthMethod
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHost
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.ssh.PinnedHostKeyVerifier
import dev.motty.ssh.SshAuth
import dev.motty.ssh.SshConnector
import dev.motty.ssh.SshKeys
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.userauth.UserAuthException
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Pairing failed; [message] is meant for the user. */
class PairingException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Adds a host from a `motty-host pair` code: logs in with the code's throwaway key, accepting only
 * the host key the code names, and hands this phone's new key to `motty-host pair-accept`, which
 * adds it once the user typed y at the host. The host is then saved as a normal key login.
 */
class QrPairing(
    private val hosts: HostRepository,
    private val keys: SshKeyRepository,
    private val knownHosts: KnownHostRepository,
) {
    /**
     * Blocks until the host answered; call off the main thread. [onWaiting] gets this phone's key
     * fingerprint when the host asks the user, who compares it with the one the host shows.
     */
    fun pair(code: PairingCode, deviceName: String, nowSeconds: Long, onWaiting: (String) -> Unit): Host {
        val phoneKey = SshKeys.generateEd25519("${code.name.replace(' ', '-')}@motty")
        val throwaway = SshKeys.ed25519FromSeed(code.seed, "motty-pair")
        val verifier = PinnedHostKeyVerifier(code.hostKeyType, code.hostKeyFingerprint)
        val reply = try {
            SshConnector.connect(code.host, code.port, code.user, SshAuth.PrivateKey(throwaway.privateKey), verifier).use { client ->
                exchange(client, phoneKey.publicKey, deviceName) { onWaiting(SshKeys.fingerprint(phoneKey.publicKey)) }
            }
        } catch (e: PairingException) {
            throw e
        } catch (e: Exception) {
            throw PairingException(describe(e, code, verifier, nowSeconds), e)
        }
        if (!reply.optBoolean("ok")) throw PairingException(reply.optString("error").ifBlank { "The host refused the pairing" }.replaceFirstChar { it.uppercase() })

        knownHosts.trust(KnownHost(KnownHostRepository.address(code.host, code.port), code.hostKeyType, code.hostKeyFingerprint))
        val key = keys.add(code.name, phoneKey.publicKey, phoneKey.privateKey)
        val existing = hosts.all().firstOrNull { it.hostname == code.host && it.port == code.port && it.username == code.user }
        val host = (existing ?: Host(name = code.name, hostname = code.host, port = code.port, username = code.user))
            .copy(auth = AuthMethod.KEY, keyId = key.id)
        hosts.save(host)

        // The first login with the new key, as every later connection makes it.
        try {
            SshConnector.connect(code.host, code.port, code.user, SshAuth.PrivateKey(phoneKey.privateKey), verifier).close()
        } catch (e: Exception) {
            throw PairingException("Paired and saved, but logging in with this phone's key failed: ${e.message ?: e.javaClass.simpleName}", e)
        }
        return host
    }

    /** Sends the phone's key to the throwaway key's forced command and returns its JSON reply. */
    private fun exchange(client: SSHClient, publicKey: String, deviceName: String, onSent: () -> Unit): JSONObject {
        client.startSession().use { session ->
            // The host runs pair-accept whatever is asked for.
            val command = session.exec("pair-accept")
            val request = JSONObject().put("public_key", publicKey).put("name", deviceName).toString()
            command.outputStream.use { it.write(request.toByteArray()) }
            onSent()
            val stdout = command.inputStream.readBytes().decodeToString()
            command.join(10, TimeUnit.SECONDS)
            return runCatching { JSONObject(stdout) }.getOrElse {
                throw PairingException("The host did not answer as motty-host does. Is motty-host up to date?")
            }
        }
    }

    private fun describe(e: Exception, code: PairingCode, verifier: PinnedHostKeyVerifier, nowSeconds: Long): String = when {
        verifier.mismatch != null ->
            "The host's key (${verifier.mismatch}) is not the one in the code. Check that ${code.host} is the computer that shows the code."
        e is UserAuthException && code.expires in 1..<nowSeconds ->
            "This code has expired. Run motty-host pair again."
        e is UserAuthException ->
            "The host did not accept this code: it was used already, has expired or the pairing was cancelled. Run motty-host pair again."
        e is UnknownHostException || e.cause is UnknownHostException ->
            "${code.host} is unknown on this phone's network. ${REACH_HINT}"
        e is ConnectException || e is NoRouteToHostException || e is SocketTimeoutException ||
            e.cause is ConnectException || e.cause is SocketTimeoutException ->
            "Can't reach ${code.host}:${code.port}. $REACH_HINT"
        e is TransportException -> "The connection to ${code.host} broke off: ${e.message}"
        else -> e.message ?: e.javaClass.simpleName
    }

    companion object {
        const val REACH_HINT = "The phone has to reach the host over SSH: same Wi-Fi, Tailscale on both, or an open SSH port."
    }
}
