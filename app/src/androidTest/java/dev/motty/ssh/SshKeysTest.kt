package dev.motty.ssh

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.schmizz.sshj.SSHClient
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.Signature

/** Needs the full Bouncy Castle provider that MottyApplication installs. */
@RunWith(AndroidJUnit4::class)
class SshKeysTest {
    @Test
    fun generatedEd25519KeyReadsBackWithTheSamePublicKey() {
        val generated = SshKeys.generateEd25519("test@motty")
        assertTrue(generated.publicKey.startsWith("ssh-ed25519 "))
        assertTrue(generated.privateKey.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))

        val imported = SshKeys.import(generated.privateKey, "test@motty")
        assertEquals(generated.publicKey, imported.publicKey)
        assertFalse(SshKeys.isEncrypted(generated.privateKey))
    }

    @Test
    fun passphraseKeysImportDecryptedWithTheSamePublicKey() {
        for ((name, fixture) in EncryptedKeyFixtures.ALL) {
            assertTrue(name, SshKeys.isEncrypted(fixture.privateKey))
            val imported = SshKeys.import(fixture.privateKey, "test@motty", EncryptedKeyFixtures.PASSPHRASE)

            assertEquals(name, "${fixture.publicKey} test@motty", imported.publicKey)
            assertFalse(name, SshKeys.isEncrypted(imported.privateKey))
            assertTrue(name, imported.privateKey.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
            // Stored keys are loaded without a passphrase when connecting.
            val stored = SSHClient().loadKeys(imported.privateKey, null, null)
            assertEquals(name, fixture.publicKey, SshKeys.publicKeyLine(stored.public))
        }
    }

    @Test
    fun decryptedKeysStillSign() {
        val data = "motty".toByteArray()
        for ((name, fixture) in EncryptedKeyFixtures.ALL) {
            val imported = SshKeys.import(fixture.privateKey, "test@motty", EncryptedKeyFixtures.PASSPHRASE)
            val keys = SSHClient().loadKeys(imported.privateKey, null, null)
            val algorithm = when (keys.private.algorithm) {
                "RSA" -> "SHA256withRSA"
                "EC", "ECDSA" -> "SHA256withECDSA"
                else -> "Ed25519"
            }
            val signer = Signature.getInstance(algorithm, BouncyCastleProvider.PROVIDER_NAME)
            signer.initSign(keys.private)
            signer.update(data)
            val signature = signer.sign()
            val verifier = Signature.getInstance(algorithm, BouncyCastleProvider.PROVIDER_NAME)
            verifier.initVerify(keys.public)
            verifier.update(data)
            assertTrue(name, verifier.verify(signature))
        }
    }

    @Test
    fun passphraseKeyNeedsTheRightPassphrase() {
        val key = EncryptedKeyFixtures.ED25519_AES256_CTR.privateKey
        assertThrows(IllegalArgumentException::class.java) { SshKeys.import(key, "test@motty") }
        val wrong = assertThrows(IllegalArgumentException::class.java) { SshKeys.import(key, "test@motty", "nope") }
        assertEquals("Wrong passphrase", wrong.message)
    }
}
