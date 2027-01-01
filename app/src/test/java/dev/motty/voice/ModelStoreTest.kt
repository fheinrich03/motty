package dev.motty.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

/** The download, check and unpack steps of [ModelStore], against a fake server. */
class ModelStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private class Served(val name: String, val content: ByteArray, val gz: ByteArray = gzip(content)) {
        val file = ModelFile(name, gz.size.toLong(), sha256(gz))
    }

    /** Serves files by name; [body] lets a test change the bytes on the wire. */
    private class FakeServer(vararg served: Served) : ModelFetcher {
        val files = served.associateBy { it.name }
        val requests = mutableListOf<String>()
        var length: (Served) -> Long = { it.gz.size.toLong() }
        var body: (Served) -> InputStream = { ByteArrayInputStream(it.gz) }

        override fun open(url: String): Fetched {
            requests += url
            val served = files[url] ?: throw IOException("The model server answered 404 Not Found")
            return Fetched(body(served), length(served))
        }
    }

    private val dir: File get() = File(folder.root, "asr")

    private fun store(server: FakeServer) = ModelStore(dir, server) { it.name }

    private fun leftovers(): List<String> = dir.listFiles()?.map { it.name }?.filter { it.endsWith(".part") }.orEmpty()

    @Test
    fun downloadsChecksAndUnpacksEveryMissingFileThenIsReady() {
        val vad = Served("silero_vad.onnx", ByteArray(300_000) { (it % 7).toByte() })
        val model = Served("fr-de.tzf", ByteArray(700_000) { (it % 13).toByte() })
        val server = FakeServer(vad, model)
        val store = store(server)
        val states = mutableListOf<DownloadState>()

        val result = store.install(listOf(vad.file, model.file), { states += it })

        assertEquals(DownloadState.Ready, result)
        assertEquals(DownloadState.Ready, states.last())
        assertArrayEquals(vad.content, store.path(vad.file).readBytes())
        assertArrayEquals(model.content, store.path(model.file).readBytes())
        assertTrue(store.missing(listOf(vad.file, model.file)).isEmpty())
        assertEquals(0L, store.downloadSize(listOf(vad.file, model.file)))

        val progress = states.filterIsInstance<DownloadState.Downloading>()
        val total = vad.file.size + model.file.size
        assertTrue(progress.all { it.total == total })
        assertEquals(progress.map { it.read }.sorted(), progress.map { it.read })
        assertEquals(total, progress.last().read)
        assertEquals(100, progress.last().percent)
        // Each file is unpacked right after its download, in order.
        assertEquals(
            listOf(vad.file, model.file),
            states.filterIsInstance<DownloadState.Unpacking>().map { it.file },
        )
        assertEquals(leftovers(), emptyList<String>())
    }

    @Test
    fun skipsFilesThatAreAlreadyStored() {
        val vad = Served("silero_vad.onnx", "vad".toByteArray())
        val model = Served("en-ru-uk.tzf", "english".toByteArray())
        val server = FakeServer(vad, model)
        val store = store(server)
        store.install(listOf(vad.file), {})
        server.requests.clear()

        assertEquals(model.file.size, store.downloadSize(listOf(vad.file, model.file)))
        assertEquals(DownloadState.Ready, store.install(listOf(vad.file, model.file), {}))
        assertEquals(listOf("en-ru-uk.tzf"), server.requests)
    }

    @Test
    fun refusesADownloadWithAnotherChecksumAndKeepsNothing() {
        val model = Served("fr-de.tzf", "german".toByteArray())
        val server = FakeServer(model)
        // Same length, one byte changed on the wire.
        server.body = { served -> ByteArrayInputStream(served.gz.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }) }
        val store = store(server)

        val result = store.install(listOf(model.file), {})

        assertTrue(result is DownloadState.Failed)
        assertTrue((result as DownloadState.Failed).message.contains("checksum"))
        assertFalse(store.isInstalled(model.file))
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun refusesALengthThatDoesNotMatchThePinnedSize() {
        val model = Served("fr-de.tzf", "german".toByteArray())
        val server = FakeServer(model)
        server.length = { it.gz.size + 10L }
        val store = store(server)

        val result = store.install(listOf(model.file), {})

        assertTrue((result as DownloadState.Failed).message.contains("expected"))
        assertFalse(store.isInstalled(model.file))
    }

    @Test
    fun aDownloadThatBreaksOffFailsAndLeavesNoPartialFile() {
        val model = Served("fr-de.tzf", ByteArray(500_000) { it.toByte() })
        val server = FakeServer(model)
        server.length = { -1 }
        server.body = { served -> ByteArrayInputStream(served.gz, 0, served.gz.size / 2) }
        val store = store(server)

        val result = store.install(listOf(model.file), {})

        assertTrue((result as DownloadState.Failed).message.contains("broke off"))
        assertFalse(store.isInstalled(model.file))
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun aNetworkErrorFailsWithItsMessage() {
        val store = store(FakeServer())
        val missing = ModelFile("tinylid.bin", 10, "00")

        val result = store.install(listOf(missing), {})

        assertEquals(DownloadState.Failed("The model server answered 404 Not Found"), result)
    }

    @Test
    fun aDamagedArchiveWithTheRightChecksumIsNotStored() {
        // The pinned checksum matches the bytes, but they are not gzip: unpacking fails.
        val broken = Served("fr-de.tzf", "x".toByteArray(), gz = "not gzip at all".toByteArray())
        val store = store(FakeServer(broken))

        val result = store.install(listOf(broken.file), {})

        assertTrue(result is DownloadState.Failed)
        assertFalse(store.isInstalled(broken.file))
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun cancellingStopsTheCurrentFileAndKeepsTheFinishedOnes() {
        val vad = Served("silero_vad.onnx", ByteArray(100_000) { 1 })
        // Random bytes do not compress, so the download takes several progress steps.
        val model = Served("fr-de.tzf", ByteArray(2_000_000).also { java.util.Random(1).nextBytes(it) })
        val store = store(FakeServer(vad, model))
        var cancel = false

        val result = store.install(
            listOf(vad.file, model.file),
            { state -> if (state is DownloadState.Downloading && state.file == model.file) cancel = true },
            cancelled = { cancel },
        )

        assertEquals(DownloadState.Cancelled, result)
        assertTrue(store.isInstalled(vad.file))
        assertFalse(store.isInstalled(model.file))
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun deletesAllFilesAndOnlyTheUnpinnedOnes() {
        val vad = Served("silero_vad.onnx", "vad".toByteArray())
        val model = Served("fr-de.tzf", "german".toByteArray())
        val store = store(FakeServer(vad, model))
        store.install(listOf(vad.file, model.file), {})
        File(dir, "0123456789ab-fr-de.tzf").writeText("an older revision")
        File(dir, "${model.file.storedName}.gz.part").writeText("interrupted")

        store.removeUnpinned(listOf(vad.file, model.file))
        assertEquals(setOf(vad.file.storedName, model.file.storedName), dir.list()!!.toSet())

        store.delete(model.file)
        assertEquals(setOf(vad.file.storedName), dir.list()!!.toSet())

        store.deleteAll()
        assertEquals(0L, store.storedBytes())
        assertTrue(store.missing(listOf(vad.file, model.file)).size == 2)
    }

    @Test
    fun pinnedFilesCoverEveryLanguageAndPointAtThePinnedRevision() {
        assertEquals(listOf(AsrModels.vad, AsrModels.english), AsrModels.filesFor(VoiceLanguage.ENGLISH))
        assertEquals(listOf(AsrModels.vad, AsrModels.german), AsrModels.filesFor(VoiceLanguage.GERMAN))
        assertEquals(AsrModels.all.toSet(), AsrModels.filesFor(VoiceLanguage.AUTO).toSet())
        assertEquals(AsrModels.german, AsrModels.recognizerFor("de"))
        assertEquals(AsrModels.english, AsrModels.recognizerFor("en"))
        for (file in AsrModels.all) {
            assertEquals(64, file.sha256.length)
            assertTrue(AsrModels.url(file).startsWith("https://huggingface.co/TelegramMessenger/TinyASR/resolve/${AsrModels.REVISION}/models/"))
            assertTrue(AsrModels.url(file).endsWith("/${file.name}.gz"))
        }
    }

    private companion object {
        fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
