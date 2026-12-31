package dev.motty.ssh

import android.util.Base64
import com.hierynomus.sshj.common.KeyDecryptionFailedException
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.bouncycastle.asn1.ASN1OctetString
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import java.security.KeyPair
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.RSAPrivateCrtKey

/** A key pair as text: an OpenSSH private key and its authorized_keys line. */
class KeyPairText(val privateKey: String, val publicKey: String)

/** Generating, importing and formatting SSH keys. */
object SshKeys {
    private const val ED25519 = "ssh-ed25519"
    private const val OPENSSH_BEGIN = "-----BEGIN OPENSSH PRIVATE KEY-----"
    private const val OPENSSH_END = "-----END OPENSSH PRIVATE KEY-----"
    private val OPENSSH_MAGIC = "openssh-key-v1\u0000".toByteArray()
    private val PUTTY_ENCRYPTION = Regex("""^Encryption:\s*(\S+)""", RegexOption.MULTILINE)

    /** Generates an Ed25519 key in software and returns it in OpenSSH format. */
    fun generateEd25519(comment: String): KeyPairText = ed25519FromSeed(Ed25519PrivateKeyParameters(SecureRandom()).encoded, comment)

    /** The Ed25519 key with this 32-byte [seed] (its private key), in OpenSSH format. */
    fun ed25519FromSeed(seed: ByteArray, comment: String): KeyPairText {
        val public = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
        val publicBlob = Buffer.PlainBuffer().putString(ED25519).putBytes(public).compactData
        val privateFields = Buffer.PlainBuffer().putRawBytes(publicBlob).putBytes(seed + public).compactData
        val publicKey = "$ED25519 ${Base64.encodeToString(publicBlob, Base64.NO_WRAP)} $comment"
        return KeyPairText(openSshPrivateKey(publicBlob, privateFields, comment), publicKey)
    }

    /**
     * Whether a pasted private key is protected by a passphrase: an OpenSSH key with a cipher, an
     * encrypted PEM or PKCS#8 key, or an encrypted PuTTY key.
     */
    fun isEncrypted(privateKey: String): Boolean {
        if ("Proc-Type: 4,ENCRYPTED" in privateKey || "-----BEGIN ENCRYPTED PRIVATE KEY-----" in privateKey) return true
        PUTTY_ENCRYPTION.find(privateKey)?.let { return it.groupValues[1] != "none" }
        val cipher = openSshCipher(privateKey) ?: return false
        return cipher != "none"
    }

    private fun openSshCipher(privateKey: String): String? {
        val start = privateKey.indexOf(OPENSSH_BEGIN)
        val end = privateKey.indexOf(OPENSSH_END)
        if (start < 0 || end < start) return null
        val base64 = privateKey.substring(start + OPENSSH_BEGIN.length, end).filterNot { it.isWhitespace() }
        val body = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return null
        if (body.size <= OPENSSH_MAGIC.size || !body.copyOf(OPENSSH_MAGIC.size).contentEquals(OPENSSH_MAGIC)) return null
        return runCatching { Buffer.PlainBuffer(body.copyOfRange(OPENSSH_MAGIC.size, body.size)).readString() }.getOrNull()
    }

    /**
     * Parses a pasted private key (OpenSSH, PEM or PuTTY) and returns it with its public key line.
     * A key protected by a passphrase is decrypted with [passphrase] and returned unencrypted in
     * OpenSSH format, so it can be stored like any other key. Throws if sshj can't read it.
     */
    fun import(privateKey: String, comment: String, passphrase: String? = null): KeyPairText {
        val text = privateKey.trim() + "\n"
        if (!isEncrypted(text)) {
            val provider = SSHClient().loadKeys(text, null, null)
            return KeyPairText(text, "${publicKeyLine(provider.public)} $comment".trim())
        }
        require(!passphrase.isNullOrEmpty()) { "This key is protected by a passphrase" }
        val provider = SSHClient().loadKeys(text, null, PasswordUtils.createOneOff(passphrase.toCharArray()))
        val private = try {
            // Read the private key first: it decrypts once and caches the pair for getPublic.
            provider.private
        } catch (e: KeyDecryptionFailedException) {
            throw IllegalArgumentException("Wrong passphrase", e)
        }
        val keyPair = KeyPair(provider.public, private)
        val unencrypted = openSshPrivateKey(keyPair, comment)
        val publicKey = publicKeyLine(keyPair.public)
        check(publicKeyLine(SSHClient().loadKeys(unencrypted, null, null).public) == publicKey) {
            "The decrypted key doesn't read back"
        }
        return KeyPairText(unencrypted, "$publicKey $comment".trim())
    }

    /** The key pair in the unencrypted OpenSSH format, for the key types sshj signs with. */
    private fun openSshPrivateKey(keyPair: KeyPair, comment: String): String {
        val publicBlob = Buffer.PlainBuffer().putPublicKey(keyPair.public).compactData
        val fields = Buffer.PlainBuffer()
        when (val private = keyPair.private) {
            // RSA lists its fields in another order than the public key does.
            is RSAPrivateCrtKey -> fields.putString(KeyType.RSA.toString())
                .putMPInt(private.modulus)
                .putMPInt(private.publicExponent)
                .putMPInt(private.privateExponent)
                .putMPInt(private.crtCoefficient)
                .putMPInt(private.primeP)
                .putMPInt(private.primeQ)
            is ECPrivateKey -> fields.putRawBytes(publicBlob).putMPInt(private.s)
            else -> {
                val type = KeyType.fromKey(keyPair.public)
                require(type == KeyType.ED25519) { "Can't store $type keys" }
                val public = Buffer.PlainBuffer(publicBlob).run {
                    readString()
                    readBytes()
                }
                fields.putRawBytes(publicBlob).putBytes(ed25519Seed(private) + public)
            }
        }
        return openSshPrivateKey(publicBlob, fields.compactData, comment)
    }

    /** The 32-byte seed of an Ed25519 key, from its PKCS#8 encoding. */
    private fun ed25519Seed(key: PrivateKey): ByteArray =
        ASN1OctetString.getInstance(PrivateKeyInfo.getInstance(key.encoded).parsePrivateKey()).octets

    /**
     * An unencrypted `openssh-key-v1` file. [privateFields] are the key type and the key's fields
     * as OpenSSH writes them in the private section, before the comment.
     */
    private fun openSshPrivateKey(publicBlob: ByteArray, privateFields: ByteArray, comment: String): String {
        val check = SecureRandom().nextInt().toLong() and 0xFFFFFFFFL
        val section = Buffer.PlainBuffer()
            .putUInt32(check)
            .putUInt32(check)
            .putRawBytes(privateFields)
            .putString(comment)
        var pad = 1
        while (section.available() % 8 != 0) section.putByte((pad++).toByte())
        val body = Buffer.PlainBuffer()
            .putRawBytes(OPENSSH_MAGIC)
            .putString("none")
            .putString("none")
            .putBytes(ByteArray(0))
            .putUInt32(1)
            .putBytes(publicBlob)
            .putBytes(section.compactData)
            .compactData
        val base64 = Base64.encodeToString(body, Base64.NO_WRAP).chunked(70).joinToString("\n")
        return "$OPENSSH_BEGIN\n$base64\n$OPENSSH_END\n"
    }

    fun publicKeyLine(key: PublicKey): String {
        val blob = Buffer.PlainBuffer().putPublicKey(key).compactData
        return "${KeyType.fromKey(key)} ${Base64.encodeToString(blob, Base64.NO_WRAP)}"
    }

    /** OpenSSH-style SHA-256 fingerprint, such as "SHA256:abc...". */
    fun fingerprint(key: PublicKey): String = fingerprint(Buffer.PlainBuffer().putPublicKey(key).compactData)

    /** The fingerprint of an authorized_keys line such as "ssh-ed25519 AAAA... comment". */
    fun fingerprint(publicKeyLine: String): String =
        fingerprint(Base64.decode(publicKeyLine.trim().split(Regex("\\s+"))[1], Base64.DEFAULT))

    private fun fingerprint(blob: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(blob)
        return "SHA256:" + Base64.encodeToString(digest, Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
