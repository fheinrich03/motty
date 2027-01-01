package dev.motty.transfer

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** The encrypted container: round trip, wrong passphrase, tampering, foreign files. */
@RunWith(AndroidJUnit4::class)
class ExportFileTest {
    private val plain = """{"secret":"-----BEGIN OPENSSH PRIVATE KEY-----"}""".toByteArray()
    private val passphrase = "correct horse battery".toCharArray()

    @Test
    fun roundTripsAndHidesThePayload() {
        val sealed = ExportFile.seal(plain, passphrase)

        assertTrue(ExportFile.looksLikeExport(sealed))
        assertFalse(sealed.decodeToString().contains("PRIVATE KEY"))
        assertArrayEquals(plain, ExportFile.open(sealed, passphrase))
    }

    @Test
    fun usesAFreshSaltAndNonceEachTime() {
        assertNotEquals(ExportFile.seal(plain, passphrase).toList(), ExportFile.seal(plain, passphrase).toList())
    }

    @Test
    fun rejectsAWrongPassphrase() {
        val sealed = ExportFile.seal(plain, passphrase)

        assertOpenFails(sealed, "correct horse battery!".toCharArray(), ExportFile.WRONG_PASSPHRASE)
    }

    @Test
    fun rejectsAChangedPayload() {
        val sealed = ExportFile.seal(plain, passphrase)
        sealed[sealed.size - 20] = (sealed[sealed.size - 20].toInt() xor 1).toByte()

        assertOpenFails(sealed, passphrase, ExportFile.WRONG_PASSPHRASE)
    }

    @Test
    fun rejectsAChangedHeader() {
        // Salt (from byte 13) and nonce are authenticated with the payload
        for (index in listOf(14, 30, 40)) {
            val sealed = ExportFile.seal(plain, passphrase)
            sealed[index] = (sealed[index].toInt() xor 1).toByte()
            assertOpenFails(sealed, passphrase, ExportFile.WRONG_PASSPHRASE)
        }
    }

    @Test
    fun rejectsExcessiveKeyDerivationCost() {
        val sealed = ExportFile.seal(plain, passphrase)
        sealed[10] = 30 // log2 N: 2^30 would need 128 GiB

        assertOpenFails(sealed, passphrase, ExportFile.DAMAGED)
    }

    @Test
    fun namesFilesFromANewerMotty() {
        val sealed = ExportFile.seal(plain, passphrase)
        sealed[8] = 2

        assertOpenFails(sealed, passphrase, ExportFile.NEWER_FORMAT)
    }

    @Test
    fun rejectsForeignAndTruncatedFiles() {
        assertFalse(ExportFile.looksLikeExport("hello".toByteArray()))
        assertOpenFails("not an export at all".toByteArray(), passphrase, ExportFile.NOT_AN_EXPORT)
        assertOpenFails(ExportFile.seal(plain, passphrase).copyOf(30), passphrase, ExportFile.DAMAGED)
    }

    @Test
    fun checksTheChosenPassphrase() {
        assertEquals("Use at least 12 characters", exportPassphraseProblem("short", "short"))
        assertEquals("The passphrases don't match", exportPassphraseProblem("long enough pass", "long enough pasS"))
        assertNull(exportPassphraseProblem("long enough pass", "long enough pass"))
    }

    private fun assertOpenFails(data: ByteArray, passphrase: CharArray, message: String) {
        try {
            ExportFile.open(data, passphrase)
            fail("opened a file that should fail with: $message")
        } catch (expected: ExportFileException) {
            assertEquals(message, expected.message)
        }
    }
}
