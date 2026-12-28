package dev.motty.ssh

import dev.motty.data.KnownHost
import dev.motty.data.KnownHostRepository
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.security.PublicKey

/** What the user needs to decide about an unknown host key. */
class HostKeyPrompt(
    val address: String,
    val keyType: String,
    val fingerprint: String,
    /** The trusted fingerprint, if the key changed. */
    val previousFingerprint: String? = null,
)

/**
 * Trust on first use: an unknown key is shown to the user via [confirm] (which blocks the SSH
 * thread until they answer); a key that differs from the trusted one is rejected.
 */
class TofuHostKeyVerifier(
    private val knownHosts: KnownHostRepository,
    private val confirm: (HostKeyPrompt) -> Boolean,
) : HostKeyVerifier {
    /** Set when a connection was refused because the host key changed. */
    var changedKey: HostKeyPrompt? = null
        private set

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val address = KnownHostRepository.address(hostname, port)
        val keyType = KeyType.fromKey(key).toString()
        val fingerprint = SshKeys.fingerprint(key)
        val known = knownHosts.find(address)
        if (known != null) {
            if (known.keyType == keyType && known.fingerprint == fingerprint) return true
            changedKey = HostKeyPrompt(address, keyType, fingerprint, known.fingerprint)
            return false
        }
        if (!confirm(HostKeyPrompt(address, keyType, fingerprint))) return false
        knownHosts.trust(KnownHost(address, keyType, fingerprint))
        return true
    }

    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> =
        listOfNotNull(knownHosts.find(KnownHostRepository.address(hostname, port))?.keyType)
}
