package dev.motty.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import dev.motty.data.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** Mono 16 kHz float audio, what tinyasr takes. */
interface AudioSource {
    fun start()

    /** Blocks until [buffer] has audio; returns how many samples, or a negative error. */
    fun read(buffer: FloatArray): Int

    fun stop()
}

/** The phone's microphone, tuned for speech recognition. */
class MicrophoneSource(private val context: Context) : AudioSource {
    private var record: AudioRecord? = null

    // The dictation buttons ask for RECORD_AUDIO first; this check keeps a revoked permission from crashing.
    @SuppressLint("MissingPermission")
    override fun start() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw SpeechException("motty may not use the microphone. Allow it in Android's app settings.")
        }
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val created = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
            maxOf(minimum, SAMPLE_RATE / 2 * Float.SIZE_BYTES),
        )
        if (created.state != AudioRecord.STATE_INITIALIZED) {
            created.release()
            throw SpeechException("The microphone is not available. Another app may be using it.")
        }
        created.startRecording()
        record = created
    }

    override fun read(buffer: FloatArray): Int = record?.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING) ?: -1

    override fun stop() {
        record?.run {
            stop()
            release()
        }
        record = null
    }

    companion object {
        const val SAMPLE_RATE = 16_000
    }
}

/** What dictation is doing; [owner] is the screen that started it (terminal or a composer). */
sealed interface DictationState {
    data object Idle : DictationState

    data class Recording(override val owner: String, val seconds: Float, val level: Float) : DictationState

    data class Transcribing(override val owner: String) : DictationState

    val owner: String? get() = null
}

/**
 * Records from the microphone until [stop], then recognizes the whole recording on this phone and
 * hands the text to the screen that started it. One dictation at a time. [source] and [engine]
 * can be replaced in tests.
 */
object Dictation {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile
    private var stopRequested = false

    @Volatile
    private var cancelRequested = false

    var state by mutableStateOf<DictationState>(DictationState.Idle)
        private set

    var source: (Context) -> AudioSource = { MicrophoneSource(it.applicationContext) }
    var engine: (Context) -> SpeechEngine = { VoiceModels.engine(it) }

    /** Five minutes, about 19 MiB of audio. */
    const val MAX_SECONDS = 300

    val busy: Boolean get() = state != DictationState.Idle

    /**
     * Starts recording for [owner]. [onText] gets the transcript on the main thread, [onError] a
     * readable message (also "nothing was heard").
     */
    fun start(context: Context, owner: String, onText: (String) -> Unit, onError: (String) -> Unit) {
        if (busy) return
        val appContext = context.applicationContext
        val language = VoiceModels.language
        stopRequested = false
        cancelRequested = false
        state = DictationState.Recording(owner, 0f, 0f)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val pcm = record(appContext, owner) ?: return@runCatching null
                    if (cancelRequested) return@runCatching null
                    withContext<Unit>(Dispatchers.Main) { state = DictationState.Transcribing(owner) }
                    val fallback = AppSettings.voiceFallback.label
                    engine(appContext).transcribe(pcm, language, fallback)
                }
            }
            state = DictationState.Idle
            result.onSuccess { transcript ->
                if (transcript == null) return@onSuccess
                if (transcript.language.sure && language == VoiceLanguage.AUTO) {
                    AppSettings.voiceFallback.value = AppSettings.voiceFallback.options.indexOf(transcript.language.code).coerceAtLeast(0)
                }
                if (transcript.text.isBlank()) onError("Nothing was heard") else onText(transcript.text)
            }.onFailure { error ->
                VoiceModels.changed()
                onError(error.message ?: "Dictation failed")
            }
        }
    }

    /** Ends the recording and recognizes it. */
    fun stop() {
        stopRequested = true
    }

    /** Ends the recording and throws it away. */
    fun cancel() {
        cancelRequested = true
        stopRequested = true
    }

    /** Records until stopped, cancelled or [MAX_SECONDS]; null if cancelled. Runs on an IO thread. */
    private suspend fun record(context: Context, owner: String): FloatArray? {
        val source = source(context)
        val chunk = FloatArray(MicrophoneSource.SAMPLE_RATE / 10)
        var audio = FloatArray(MicrophoneSource.SAMPLE_RATE * 10)
        var count = 0
        source.start()
        try {
            while (!stopRequested && scope.isActive && count < MAX_SECONDS * MicrophoneSource.SAMPLE_RATE) {
                val read = source.read(chunk)
                if (read < 0) throw SpeechException("The microphone stopped delivering audio ($read).")
                if (read == 0) continue
                if (count + read > audio.size) audio = audio.copyOf(audio.size * 2)
                chunk.copyInto(audio, count, 0, read)
                count += read
                val seconds = count.toFloat() / MicrophoneSource.SAMPLE_RATE
                val level = rms(chunk, read)
                withContext<Unit>(Dispatchers.Main) {
                    if (!cancelRequested) state = DictationState.Recording(owner, seconds, level)
                }
            }
        } finally {
            source.stop()
        }
        return if (cancelRequested) null else audio.copyOf(count)
    }

    /** Loudness of a chunk, 0 to 1, scaled so normal speech fills about half. */
    private fun rms(samples: FloatArray, count: Int): Float {
        var sum = 0.0
        for (i in 0 until count) sum += samples[i] * samples[i]
        return (sqrt(sum / count) * 6).toFloat().coerceIn(0f, 1f)
    }
}
