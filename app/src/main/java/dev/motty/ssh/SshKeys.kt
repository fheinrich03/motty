package dev.motty.ssh

import android.util.Base64
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.PublicKey
import java.security.SecureRandom

/** A key pair as text: an OpenSSH private key and its authorized_keys line. */
class KeyPairText(val privateKey: String, val publicKey: String)

/** Generating, importing and formatting SSH keys. */
object SshKeys {
    private const val ED25519 = "ssh-ed25519"

    /** Generates an Ed25519 key in software and returns it in OpenSSH format. */
    fun generateEd25519(comment: String): KeyPairText {
        val random = SecureRandom()
        val private = Ed25519PrivateKeyParameters(random)
        val seed = private.encoded
        val public = private.generatePublicKey().encoded

        val publicBlob = sshBlob {
            string(ED25519.toByteArray())
            string(public)
        }
        val check = random.nextInt()
        val privateSection = sshBlob {
            int(check)
            int(check)
            string(ED25519.toByteArray())
            string(public)
            string(seed + public)
            string(comment.toByteArray())
            var pad = 1
            while (size() % 8 != 0) write(pad++)
        }
        val body = sshBlob {
            write("openssh-key-v1".toByteArray())
            write(0)
            string("none".toByteArray())
            string("none".toByteArray())
            string(ByteArray(0))
            int(1)
            string(publicBlob)
            string(privateSection)
        }
        val base64 = Base64.encodeToString(body, Base64.NO_WRAP).chunked(70).joinToString("\n")
        val privateKey = "-----BEGIN OPENSSH PRIVATE KEY-----\n$base64\n-----END OPENSSH PRIVATE KEY-----\n"
        return KeyPairText(privateKey, "$ED25519 ${Base64.encodeToString(publicBlob, Base64.NO_WRAP)} $comment")
    }

    /**
     * Parses a pasted private key (OpenSSH or PEM, without passphrase) and returns it with its
     * public key line. Throws if sshj can't read it.
     */
    fun import(privateKey: String, comment: String): KeyPairText {
        val text = privateKey.trim() + "\n"
        val provider = SSHClient().loadKeys(text, null, null)
        return KeyPairText(text, "${publicKeyLine(provider.public)} $comment".trim())
    }

    fun publicKeyLine(key: PublicKey): String {
        val blob = Buffer.PlainBuffer().putPublicKey(key).compactData
        return "${KeyType.fromKey(key)} ${Base64.encodeToString(blob, Base64.NO_WRAP)}"
    }

    /** OpenSSH-style SHA-256 fingerprint, such as "SHA256:abc...". */
    fun fingerprint(key: PublicKey): String {
        val blob = Buffer.PlainBuffer().putPublicKey(key).compactData
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(blob)
        return "SHA256:" + Base64.encodeToString(digest, Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private class BlobWriter(private val bytes: ByteArrayOutputStream) : DataOutputStream(bytes) {
        fun string(value: ByteArray) {
            writeInt(value.size)
            write(value)
        }

        fun int(value: Int) = writeInt(value)
    }

    private fun sshBlob(build: BlobWriter.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        BlobWriter(bytes).apply(build).flush()
        return bytes.toByteArray()
    }
}
