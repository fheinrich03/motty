package dev.motty.voice

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.motty.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Whether dictation in a language can start, as Settings › Voice and the dictation buttons show it. */
sealed interface ModelStatus {
    data object Ready : ModelStatus

    /** [bytes] still need to be downloaded. */
    data class Missing(val bytes: Long) : ModelStatus

    data class Downloading(val state: DownloadState) : ModelStatus

    data class Failed(val message: String, val bytes: Long) : ModelStatus
}

/**
 * The downloaded speech models of this process: where they are stored (the app's no-backup files),
 * the one download that may run at a time, and the tinyasr engine that uses them. Compose reads
 * [status] and recomposes when a download moves on or files are deleted.
 */
object VoiceModels {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var store: ModelStore? = null
    private var engine: TinyAsrEngine? = null

    /** The running download's last step, or the result of the last one until the next starts. */
    var download by mutableStateOf<DownloadState?>(null)
        private set

    /** Bumped when files appear or vanish, so [status] is read again. */
    private var revision by mutableIntStateOf(0)

    @Volatile
    private var cancelRequested = false

    val downloading: Boolean get() = download is DownloadState.Downloading || download is DownloadState.Unpacking

    fun store(context: Context): ModelStore = store ?: synchronized(this) {
        store ?: ModelStore(File(context.applicationContext.noBackupFilesDir, "asr"), HttpModelFetcher()).also {
            it.removeUnpinned()
            store = it
        }
    }

    fun engine(context: Context): TinyAsrEngine = engine ?: synchronized(this) {
        engine ?: TinyAsrEngine(store(context)).also { engine = it }
    }

    /** The language chosen in Settings › Voice. */
    val language: VoiceLanguage get() = VoiceLanguage.entries[AppSettings.voiceLanguage.value]

    fun status(context: Context, language: VoiceLanguage = this.language): ModelStatus {
        revision
        val state = download
        if (downloading && state != null) return ModelStatus.Downloading(state)
        val bytes = store(context).downloadSize(AsrModels.filesFor(language))
        return when {
            bytes == 0L -> ModelStatus.Ready
            state is DownloadState.Failed -> ModelStatus.Failed(state.message, bytes)
            else -> ModelStatus.Missing(bytes)
        }
    }

    /** Bytes the downloaded models take on this phone. */
    fun storedBytes(context: Context): Long {
        revision
        return store(context).storedBytes()
    }

    /** Downloads what dictation in [language] still needs; one download at a time. */
    fun download(context: Context, language: VoiceLanguage = this.language) {
        if (downloading) return
        val store = store(context)
        val files = AsrModels.filesFor(language)
        cancelRequested = false
        download = DownloadState.Downloading(files.first(), 0, store.downloadSize(files))
        scope.launch {
            withContext(Dispatchers.IO) {
                store.install(files, { state -> scope.launch { if (downloading || state !is DownloadState.Downloading) { download = state } } }, { cancelRequested })
            }
            revision++
        }
    }

    fun cancel() {
        cancelRequested = true
    }

    /** Deletes every downloaded model and frees the loaded ones. */
    fun deleteAll(context: Context) {
        if (downloading) return
        scope.launch {
            withContext(Dispatchers.IO) {
                engine?.release()
                store(context).deleteAll()
            }
            download = null
            revision++
        }
    }

    /** After tinyasr refused a file and it was deleted. */
    internal fun changed() {
        scope.launch { revision++ }
    }
}

/** "71 MB", the way download sizes are shown. */
fun megabytes(bytes: Long): String = "${(bytes + 500_000) / 1_000_000} MB"
