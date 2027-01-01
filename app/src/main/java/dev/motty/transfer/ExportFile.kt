package dev.motty.transfer

import org.bouncycastle.crypto.generators.SCrypt
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Why an export file could not be opened. The message is safe to show and never quotes the file. */
class ExportFileException(message: String) : Exception(message)

/**
 * The encrypted container of an export file: a header, then the payload encrypted with
 * AES-256-GCM under a key that scrypt derives from the passphrase. The whole header is the
 * GCM's associated data, so a changed parameter fails like a changed payload.
 *
 * Layout: magic `MOTTYEXP` · format version (1 byte) · KDF (1 byte, 1 = scrypt) ·
 * scrypt log2 N, r, p (1 byte each) · salt (16 bytes) · nonce (12 bytes) · ciphertext and 16-byte tag.
 */
object ExportFile {
    /** Shortest passphrase the export accepts. */
    const val MIN_PASSPHRASE_LENGTH = 12

    /** Larger files are not motty exports; keeps a wrong pick from filling the memory. */
    const val MAX_FILE_SIZE = 8 * 1024 * 1024

    const val WRONG_PASSPHRASE = "Wrong passphrase, or the file is damaged"
    const val NOT_AN_EXPORT = "This is not a motty export file"
    const val NEWER_FORMAT = "This file comes from a newer motty; update motty to import it"
    const val DAMAGED = "The file is damaged"

    private val MAGIC = "MOTTYEXP".toByteArray(Charsets.US_ASCII)
    private const val VERSION: Byte = 1
    private const val KDF_SCRYPT: Byte = 1

    // OWASP's scrypt setting for 32 MiB of memory: N = 2^15, r = 8, p = 3
    private const val LOG_COST = 15
    private const val BLOCK_SIZE = 8
    private const val PARALLELISM = 3

    // A file may ask for more work than this motty writes, but not for more than 256 MiB
    private const val MAX_LOG_COST = 20
    private const val MAX_BLOCK_SIZE = 16
    private const val MAX_PARALLELISM = 16
    private const val MAX_SCRYPT_MEMORY = 256L * 1024 * 1024

    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val KEY_BYTES = 32
    private const val TAG_BITS = 128
    private const val TAG_BYTES = TAG_BITS / 8
    private val HEADER_BYTES = MAGIC.size + 5 + SALT_BYTES + NONCE_BYTES

    /** Whether [data] starts like an export file, before asking for the passphrase. */
    fun looksLikeExport(data: ByteArray): Boolean = data.size >= MAGIC.size && data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    /** Encrypts [plain] with [passphrase]; each call uses a fresh salt and nonce. */
    fun seal(plain: ByteArray, passphrase: CharArray, random: SecureRandom = SecureRandom()): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .put(MAGIC)
            .put(VERSION)
            .put(KDF_SCRYPT)
            .put(LOG_COST.toByte())
            .put(BLOCK_SIZE.toByte())
            .put(PARALLELISM.toByte())
            .put(salt)
            .put(nonce)
            .array()
        val key = deriveKey(passphrase, salt, LOG_COST, BLOCK_SIZE, PARALLELISM)
        try {
            val cipher = cipher(Cipher.ENCRYPT_MODE, key, nonce, header)
            return header + cipher.doFinal(plain)
        } finally {
            key.fill(0)
        }
    }

    /** Decrypts an export file; throws [ExportFileException] with a message for the user. */
    fun open(data: ByteArray, passphrase: CharArray): ByteArray {
        if (!looksLikeExport(data)) throw ExportFileException(NOT_AN_EXPORT)
        if (data.size < HEADER_BYTES + TAG_BYTES) throw ExportFileException(DAMAGED)
        val header = ByteBuffer.wrap(data, 0, HEADER_BYTES)
        header.position(MAGIC.size)
        if (header.get() != VERSION) throw ExportFileException(NEWER_FORMAT)
        if (header.get() != KDF_SCRYPT) throw ExportFileException(DAMAGED)
        val logCost = header.get().toInt() and 0xff
        val blockSize = header.get().toInt() and 0xff
        val parallelism = header.get().toInt() and 0xff
        if (!isAcceptedCost(logCost, blockSize, parallelism)) throw ExportFileException(DAMAGED)
        val salt = ByteArray(SALT_BYTES).also { header.get(it) }
        val nonce = ByteArray(NONCE_BYTES).also { header.get(it) }
        val key = deriveKey(passphrase, salt, logCost, blockSize, parallelism)
        try {
            val cipher = cipher(Cipher.DECRYPT_MODE, key, nonce, data.copyOfRange(0, HEADER_BYTES))
            return cipher.doFinal(data, HEADER_BYTES, data.size - HEADER_BYTES)
        } catch (wrongKeyOrData: GeneralSecurityException) {
            // GCM cannot tell a wrong passphrase from a changed byte
            throw ExportFileException(WRONG_PASSPHRASE)
        } finally {
            key.fill(0)
        }
    }

    private fun isAcceptedCost(logCost: Int, blockSize: Int, parallelism: Int): Boolean =
        logCost in 1..MAX_LOG_COST &&
            blockSize in 1..MAX_BLOCK_SIZE &&
            parallelism in 1..MAX_PARALLELISM &&
            // scrypt's own rule: N < 2^(16 r)
            logCost < 16 * blockSize &&
            128L * blockSize * (1L shl logCost) <= MAX_SCRYPT_MEMORY

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, header: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(header)
        }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, logCost: Int, blockSize: Int, parallelism: Int): ByteArray {
        val encoded = Charsets.UTF_8.encode(CharBuffer.wrap(passphrase))
        val secret = ByteArray(encoded.remaining()).also { encoded.get(it) }
        encoded.array().fill(0)
        try {
            return SCrypt.generate(secret, salt, 1 shl logCost, blockSize, parallelism, KEY_BYTES)
        } finally {
            secret.fill(0)
        }
    }
}
