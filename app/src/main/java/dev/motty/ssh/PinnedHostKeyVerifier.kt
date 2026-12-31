package dev.motty.ssh

import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.security.PublicKey

/**
 * Accepts only the host key a pairing code names, without asking: the code came from the host
 * itself. sshj is asked for that key type, so it does not settle on another of the host's keys.
 */
class PinnedHostKeyVerifier(private val keyType: String, private val fingerprint: String) : HostKeyVerifier {
    /** Set when the host offered another key than the pinned one. */
    var mismatch: String? = null
        private set

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val offered = "${KeyType.fromKey(key)} ${SshKeys.fingerprint(key)}"
        if (offered == "$keyType $fingerprint") return true
        mismatch = offered
        return false
    }

    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = listOf(keyType)
}
