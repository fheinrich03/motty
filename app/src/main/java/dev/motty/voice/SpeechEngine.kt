package dev.motty.voice

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** A recognized recording: [text] to insert, in [language]. */
data class Transcript(val text: String, val language: LanguageChoice)

/** Turns a recording into text. Blocking; [Dictation] calls it off the main thread. */
fun interface SpeechEngine {
    /**
     * [pcm] is mono 16 kHz audio in [-1, 1]. With [VoiceLanguage.AUTO], [fallback] is the language
     * to use when the spoken one is unclear.
     */
    fun transcribe(pcm: FloatArray, language: VoiceLanguage, fallback: String): Transcript
}

/** Something went wrong in recognition; [message] is readable. */
class SpeechException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * tinyasr on this phone. Every native call runs on one thread, which tinyasr pins to the big cores.
 * One recognizer stays loaded between dictations (about 120 MiB) until [IDLE_RELEASE_MS] without use
 * or until another language needs the other one.
 */
class TinyAsrEngine(private val store: ModelStore) : SpeechEngine {
    private val thread = Executors.newSingleThreadScheduledExecutor { runnable -> Thread(runnable, "motty-asr") }
    private var loaded: ModelFile? = null
    private var models = 0L
    private var lid = 0L
    private var idleRelease: ScheduledFuture<*>? = null

    override fun transcribe(pcm: FloatArray, language: VoiceLanguage, fallback: String): Transcript = try {
        thread.submit(Callable { transcribeNow(pcm, language, fallback) }).get()
    } catch (error: ExecutionException) {
        throw error.cause as? SpeechException ?: SpeechException(error.cause?.message ?: "Recognition failed", error.cause)
    }

    /** Frees the loaded models now, e.g. after the models were deleted. */
    fun release() {
        thread.submit(Callable { freeAll() }).get()
    }

    private fun transcribeNow(pcm: FloatArray, language: VoiceLanguage, fallback: String): Transcript {
        idleRelease?.cancel(false)
        val choice = language.code?.let { LanguageChoice(it, sure = true) } ?: AutoLanguage.choose(detect(pcm), fallback)
        val recognizer = AsrModels.recognizerFor(choice.code)
        ensureLoaded(recognizer)
        val json = try {
            TinyAsrNative.transcribe(models, choice.code, pcm)
        } catch (error: IllegalStateException) {
            throw SpeechException(error.message ?: "tinyasr could not start", error)
        }
        idleRelease = thread.schedule(Runnable { freeAll() }, IDLE_RELEASE_MS, TimeUnit.MILLISECONDS)
        return Transcript(TranscriptText.fromJson(json.toString(Charsets.UTF_8)), choice)
    }

    private fun detect(pcm: FloatArray): Detection? {
        if (lid == 0L) {
            val lidFile = installed(AsrModels.lid)
            val vadFile = installed(AsrModels.vad)
            lid = try {
                TinyAsrNative.lidLoad(lidFile.readBytes(), vadFile.readBytes())
            } catch (error: IllegalStateException) {
                store.delete(AsrModels.lid)
                throw SpeechException("The language model was damaged and is deleted. Download it again under $VOICE_SETTINGS.", error)
            }
        }
        return Detection.parse(TinyAsrNative.lidDetect(lid, pcm, AutoLanguage.candidates.joinToString(",")))
    }

    private fun ensureLoaded(recognizer: ModelFile) {
        if (loaded == recognizer && models != 0L) return
        if (models != 0L) TinyAsrNative.free(models)
        models = 0L
        loaded = null
        val modelPath = installed(recognizer).path
        val vadPath = installed(AsrModels.vad).path
        models = try {
            TinyAsrNative.load(modelPath, vadPath)
        } catch (error: IllegalStateException) {
            // A file tinyasr refuses is deleted, so the next try downloads it again (INTEGRATION.md).
            store.delete(recognizer)
            throw SpeechException("The speech model was damaged and is deleted (${error.message}). Download it again under $VOICE_SETTINGS.", error)
        }
        loaded = recognizer
    }

    private fun installed(file: ModelFile) = store.path(file).takeIf { it.isFile }
        ?: throw SpeechException("The speech model is not downloaded yet. Download it under $VOICE_SETTINGS.")

    private fun freeAll() {
        if (models != 0L) TinyAsrNative.free(models)
        if (lid != 0L) TinyAsrNative.lidFree(lid)
        models = 0L
        lid = 0L
        loaded = null
    }

    companion object {
        const val IDLE_RELEASE_MS = 120_000L

        /** Where the model row is, for messages. */
        const val VOICE_SETTINGS = "Settings › Keys, gestures & voice"
    }
}
