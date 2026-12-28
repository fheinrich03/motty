package dev.motty.ssh

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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
    }
}
