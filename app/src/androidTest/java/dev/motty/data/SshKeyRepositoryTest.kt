package dev.motty.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.ssh.SshKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SshKeyRepositoryTest {
    @Test
    fun storesPrivateKeysEncryptedWithTheKeystore() {
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "key-repository-test")
        dir.deleteRecursively()
        dir.mkdirs()
        val repository = SshKeyRepository(dir)
        val pair = SshKeys.generateEd25519("test@motty")

        val key = repository.add("test", pair.publicKey, pair.privateKey)

        assertEquals(pair.privateKey, repository.privateKey(key.id))
        assertEquals(listOf(key), repository.all())
        assertFalse(File(dir, "keys.json").readText().contains("OPENSSH PRIVATE KEY"))
    }
}
