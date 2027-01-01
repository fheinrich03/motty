package dev.motty.voice

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** Where a download of model files stands; [ModelStore.install] reports each step. */
sealed interface DownloadState {
    /** [read] of [total] bytes of the whole set are in, [file] is the one on the way. */
    data class Downloading(val file: ModelFile, val read: Long, val total: Long) : DownloadState {
        val percent: Int get() = if (total > 0) (read * 100 / total).toInt() else 0
    }

    /** The checksum matched; the file is being unpacked. */
    data class Unpacking(val file: ModelFile) : DownloadState

    data object Ready : DownloadState

    data object Cancelled : DownloadState

    data class Failed(val message: String) : DownloadState
}

/** A download in progress: the stream and its length (-1 if unknown). */
class Fetched(val stream: InputStream, val length: Long) : AutoCloseable {
    override fun close() = stream.close()
}

fun interface ModelFetcher {
    /** Opens [url]; throws [IOException] with a readable message when it cannot. */
    fun open(url: String): Fetched
}

/**
 * Keeps the model files in [dir]: downloads the missing ones, checks size and SHA-256 of each
 * download before anything is unpacked, and moves a file into place only when it is complete.
 * Blocking; callers run it off the main thread. Plain JVM code, so unit tests drive it with a fake
 * [ModelFetcher].
 */
class ModelStore(private val dir: File, private val fetcher: ModelFetcher, private val url: (ModelFile) -> String = AsrModels::url) {
    fun path(file: ModelFile): File = File(dir, file.storedName)

    fun isInstalled(file: ModelFile): Boolean = path(file).isFile

    fun missing(files: List<ModelFile>): List<ModelFile> = files.filterNot(::isInstalled)

    /** Bytes still to download for [files]. */
    fun downloadSize(files: List<ModelFile>): Long = missing(files).sumOf { it.size }

    /** Bytes the unpacked files take on the phone. */
    fun storedBytes(): Long = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0

    /**
     * Downloads every missing file of [files], one after the other, reporting each step to
     * [onState]. Returns [DownloadState.Ready], [DownloadState.Cancelled] (when [cancelled] turned
     * true) or [DownloadState.Failed]; a failed or cancelled file leaves nothing behind, files that
     * finished before it stay.
     */
    fun install(files: List<ModelFile>, onState: (DownloadState) -> Unit, cancelled: () -> Boolean = { false }): DownloadState {
        val todo = missing(files)
        val total = todo.sumOf { it.size }
        var done = 0L
        val result = try {
            dir.mkdirs()
            for (file in todo) {
                if (cancelled()) throw CancelledDownload()
                download(file, cancelled) { read -> onState(DownloadState.Downloading(file, done + read, total)) }
                onState(DownloadState.Unpacking(file))
                unpack(file)
                done += file.size
            }
            DownloadState.Ready
        } catch (stopped: CancelledDownload) {
            DownloadState.Cancelled
        } catch (error: IOException) {
            DownloadState.Failed(error.message ?: error.javaClass.simpleName)
        } finally {
            removeTemporary()
        }
        onState(result)
        return result
    }

    /** Deletes every stored model file. */
    fun deleteAll() {
        dir.listFiles()?.forEach { it.delete() }
    }

    /** Deletes one file, e.g. after tinyasr refused to load it, so the next dictation downloads it again. */
    fun delete(file: ModelFile) {
        path(file).delete()
    }

    /** Deletes files that are no longer pinned (an older revision) and leftovers of interrupted downloads. */
    fun removeUnpinned(pinned: List<ModelFile> = AsrModels.all) {
        val keep = pinned.map { it.storedName }.toSet()
        dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }

    private fun gzPart(file: ModelFile) = File(dir, "${file.storedName}.gz.part")

    private fun unpackedPart(file: ModelFile) = File(dir, "${file.storedName}.part")

    private fun removeTemporary() {
        dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
    }

    private fun download(file: ModelFile, cancelled: () -> Boolean, onRead: (Long) -> Unit) {
        val target = gzPart(file)
        val digest = MessageDigest.getInstance("SHA-256")
        var read = 0L
        fetcher.open(url(file)).use { fetched ->
            if (fetched.length >= 0 && fetched.length != file.size) {
                throw IOException("${file.name}: the server sent ${fetched.length} bytes, expected ${file.size}")
            }
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var lastReport = 0L
                while (true) {
                    if (cancelled()) throw CancelledDownload()
                    val count = fetched.stream.read(buffer)
                    if (count < 0) break
                    read += count
                    if (read > file.size) throw IOException("${file.name} is larger than expected")
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                    // About every 256 KiB, so progress is smooth without flooding the UI.
                    if (read - lastReport >= 256 * 1024 || read == file.size) {
                        lastReport = read
                        onRead(read)
                    }
                }
            }
        }
        if (read != file.size) throw IOException("${file.name}: the download broke off at $read of ${file.size} bytes")
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != file.sha256) throw IOException("${file.name} failed the checksum check (got $actual)")
    }

    private fun unpack(file: ModelFile) {
        val part = unpackedPart(file)
        GZIPInputStream(gzPart(file).inputStream().buffered()).use { input ->
            part.outputStream().use { input.copyTo(it, 64 * 1024) }
        }
        gzPart(file).delete()
        if (!part.renameTo(path(file))) throw IOException("Could not store ${file.name}")
    }

    private class CancelledDownload : RuntimeException()
}

/** Downloads over HTTPS, following the redirect from Hugging Face to its file host. */
class HttpModelFetcher : ModelFetcher {
    override fun open(url: String): Fetched {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "motty-android")
        }
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw IOException("The model server answered $status ${connection.responseMessage.orEmpty()}".trim())
            return Fetched(DisconnectingStream(connection), connection.contentLengthLong)
        } catch (error: UnknownHostException) {
            connection.disconnect()
            throw IOException("No connection to huggingface.co. Check the network and try again.", error)
        } catch (error: IOException) {
            connection.disconnect()
            throw error
        }
    }

    private class DisconnectingStream(private val connection: HttpURLConnection) : InputStream() {
        private val stream = connection.inputStream

        override fun read(): Int = stream.read()

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = stream.read(buffer, offset, length)

        override fun close() {
            try {
                stream.close()
            } finally {
                connection.disconnect()
            }
        }
    }
}
