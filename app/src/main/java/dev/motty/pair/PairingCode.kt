package dev.motty.pair

import android.util.Base64
import java.net.URI
import java.net.URLDecoder

/**
 * What `motty-host pair` puts in its QR code (host/README.md, "Pair with a QR code"):
 * `motty://pair?v=1&h=<address>&p=<port>&u=<user>&n=<name>&t=<host key type>&f=<fingerprint>&k=<seed>&e=<expiry>`.
 */
class PairingCode(
    val host: String,
    val port: Int,
    val user: String,
    val name: String,
    val hostKeyType: String,
    /** "SHA256:…", as SshKeys.fingerprint writes it. */
    val hostKeyFingerprint: String,
    /** The throwaway key's 32-byte Ed25519 seed. */
    val seed: ByteArray,
    /** Unix seconds after which the host refuses the throwaway key. */
    val expires: Long,
) {
    val address: String get() = "$user@$host" + if (port == 22) "" else ":$port"

    companion object {
        private const val SEED_BYTES = 32

        /** The code in [text] (a scanned QR or pasted text), or null if it isn't one. */
        fun parse(text: String): PairingCode? {
            val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
            if (uri.scheme != "motty" || uri.host != "pair") return null
            val values = uri.rawQuery.orEmpty().split('&').mapNotNull { pair ->
                val parts = pair.split('=', limit = 2)
                if (parts.size != 2) return@mapNotNull null
                runCatching { parts[0] to URLDecoder.decode(parts[1], "UTF-8") }.getOrNull()
            }.toMap()
            if (values["v"] != "1") return null
            val seed = runCatching { Base64.decode(values["k"], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) }.getOrNull()
            val port = values["p"]?.toIntOrNull()
            val host = values["h"]
            val user = values["u"]
            val keyType = values["t"]
            val fingerprint = values["f"]
            if (seed == null || seed.size != SEED_BYTES || port == null || port !in 1..65535) return null
            if (host.isNullOrBlank() || user.isNullOrBlank() || keyType.isNullOrBlank() || fingerprint.isNullOrBlank()) return null
            return PairingCode(
                host = host,
                port = port,
                user = user,
                name = values["n"].orEmpty().ifBlank { host },
                hostKeyType = keyType,
                hostKeyFingerprint = "SHA256:" + fingerprint.replace('-', '+').replace('_', '/'),
                seed = seed,
                expires = values["e"]?.toLongOrNull() ?: 0,
            )
        }
    }
}
