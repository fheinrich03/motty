package dev.motty.transfer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.AuthMethod
import dev.motty.data.HomeStyle
import dev.motty.data.Host
import dev.motty.data.HostRepository
import dev.motty.data.KnownHost
import dev.motty.data.KnownHostRepository
import dev.motty.data.SshKeyRepository
import dev.motty.input.DpadSide
import dev.motty.input.InputSettings
import dev.motty.ssh.SshKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Export on one "device" (a folder), import on another: keys end up in the second one's Keystore. */
@RunWith(AndroidJUnit4::class)
class TransferTest {
    private class MemorySettings(var settings: DeviceSettings) : SettingsStore {
        override fun read() = settings

        override fun write(settings: DeviceSettings) {
            this.settings = settings
        }
    }

    private val passphrase = "a long export passphrase".toCharArray()
    private lateinit var phoneDir: File
    private lateinit var tabletDir: File
    private val phoneSettings = MemorySettings(DeviceSettings(mapOf("chat.showAsChat" to true, "font.terminalSize" to 3), HomeStyle.TERMINAL, InputSettings(dpad = DpadSide.LEFT)))
    private val tabletSettings = MemorySettings(DeviceSettings(emptyMap(), HomeStyle.AGENT, InputSettings()))

    @Before
    fun freshDevices() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        phoneDir = File(cache, "transfer-phone").apply { deleteRecursively(); mkdirs() }
        tabletDir = File(cache, "transfer-tablet").apply { deleteRecursively(); mkdirs() }
    }

    @Test
    fun exportThenImportOnAnotherDevice() {
        val pair = SshKeys.generateEd25519("devbox@motty")
        val key = SshKeyRepository(phoneDir).add("devbox", pair.publicKey, pair.privateKey)
        HostRepository(phoneDir).save(Host(name = "devbox", hostname = "10.0.0.2", username = "felix", auth = AuthMethod.KEY, keyId = key.id))
        KnownHostRepository(phoneDir).trust(KnownHost("10.0.0.2", "ssh-ed25519", "SHA256:abc"))

        val file = Transfer(phoneDir, phoneSettings).export(passphrase)
        assertFalse(file.decodeToString().contains("PRIVATE KEY"))

        val tablet = Transfer(tabletDir, tabletSettings)
        val plan = tablet.open(file, passphrase)
        assertEquals(listOf(Match.NEW), plan.keys.map { it.second })
        assertEquals(listOf(Match.NEW), plan.hosts.map { it.second })
        assertEquals(listOf(Match.NEW), plan.knownHosts.map { it.second })

        val result = tablet.apply(plan, ImportChoice())

        assertEquals(ImportResult(added = 3, replaced = 0, skipped = 0, settings = true), result)
        val keys = SshKeyRepository(tabletDir)
        val importedKey = keys.all().single()
        assertEquals(pair.privateKey, keys.privateKey(importedKey.id))
        assertFalse(File(tabletDir, "keys.json").readText().contains("PRIVATE KEY"))
        val host = HostRepository(tabletDir).all().single()
        assertEquals("devbox", host.name)
        assertEquals(importedKey.id, host.keyId)
        assertEquals("SHA256:abc", KnownHostRepository(tabletDir).find("10.0.0.2")?.fingerprint)
        assertEquals(phoneSettings.settings, tabletSettings.settings)
    }

    @Test
    fun keepsOrReplacesEntriesThatDiffer() {
        val phoneKey = SshKeys.generateEd25519("a@motty")
        val tabletKey = SshKeys.generateEd25519("b@motty")
        SshKeyRepository(phoneDir).add("work", phoneKey.publicKey, phoneKey.privateKey)
        val localKey = SshKeyRepository(tabletDir).add("work", tabletKey.publicKey, tabletKey.privateKey)
        HostRepository(phoneDir).save(Host(name = "nas", hostname = "nas.lan", username = "admin"))
        HostRepository(tabletDir).save(Host(name = "nas", hostname = "192.168.1.5", username = "admin"))
        KnownHostRepository(phoneDir).trust(KnownHost("nas.lan", "ssh-ed25519", "SHA256:phone"))
        KnownHostRepository(tabletDir).trust(KnownHost("nas.lan", "ssh-ed25519", "SHA256:tablet"))
        val file = Transfer(phoneDir, phoneSettings).export(passphrase)
        val tablet = Transfer(tabletDir, tabletSettings)

        val plan = tablet.open(file, passphrase)
        assertEquals(2, plan.conflicts)
        val kept = tablet.apply(plan, ImportChoice(settings = false))

        assertEquals(ImportResult(added = 0, replaced = 0, skipped = 3, settings = false), kept)
        assertEquals("192.168.1.5", HostRepository(tabletDir).all().single().hostname)
        assertEquals(tabletKey.privateKey, SshKeyRepository(tabletDir).privateKey(localKey.id))
        assertEquals(HomeStyle.AGENT, tabletSettings.settings.homeStyle)

        val replaced = tablet.apply(tablet.open(file, passphrase), ImportChoice(settings = false, replaceConflicts = true))

        assertEquals(2, replaced.replaced)
        assertEquals("nas.lan", HostRepository(tabletDir).all().single().hostname)
        // The key keeps its id on this device, so hosts that used it still find it
        assertEquals(phoneKey.privateKey, SshKeyRepository(tabletDir).privateKey(localKey.id))
        // A trusted host key is never replaced by an import
        assertEquals("SHA256:tablet", KnownHostRepository(tabletDir).find("nas.lan")?.fingerprint)
    }

    @Test
    fun importingTheSameFileTwiceChangesNothing() {
        val pair = SshKeys.generateEd25519("devbox@motty")
        SshKeyRepository(phoneDir).add("devbox", pair.publicKey, pair.privateKey)
        HostRepository(phoneDir).save(Host(name = "devbox", hostname = "10.0.0.2", username = "felix"))
        val file = Transfer(phoneDir, phoneSettings).export(passphrase)
        val tablet = Transfer(tabletDir, tabletSettings)
        tablet.apply(tablet.open(file, passphrase), ImportChoice())

        val again = tablet.open(file, passphrase)

        assertTrue((again.keys + again.hosts).all { it.second == Match.SAME })
        assertEquals(ImportResult(0, 0, 0, settings = false), tablet.apply(again, ImportChoice(settings = false)))
        assertEquals(1, SshKeyRepository(tabletDir).all().size)
        assertEquals(1, HostRepository(tabletDir).all().size)
    }

    @Test
    fun aWrongPassphraseWritesNothing() {
        HostRepository(phoneDir).save(Host(name = "devbox", hostname = "10.0.0.2", username = "felix"))
        val file = Transfer(phoneDir, phoneSettings).export(passphrase)

        try {
            Transfer(tabletDir, tabletSettings).open(file, "not the passphrase".toCharArray())
            fail("opened with a wrong passphrase")
        } catch (expected: ExportFileException) {
            assertEquals(ExportFile.WRONG_PASSPHRASE, expected.message)
        }
        assertTrue(HostRepository(tabletDir).all().isEmpty())
        assertNotEquals(phoneSettings.settings, tabletSettings.settings)
    }
}
