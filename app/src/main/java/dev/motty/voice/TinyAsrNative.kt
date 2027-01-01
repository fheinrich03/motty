package dev.motty.voice

/**
 * JNI entry points into libmotty-asr.so (app/src/main/cpp/asr_jni.c), which wraps tinyasr and
 * tinylid. The natives are registered in JNI_OnLoad; keep the names and signatures in sync with
 * NATIVE_METHODS there. Every call blocks: [TinyAsrEngine] makes them all from one thread.
 */
internal object TinyAsrNative {
    init {
        System.loadLibrary("motty-asr")
    }

    /** tinyasr_version(): which model files the library reads ([AsrModels] pins files for it). */
    @JvmStatic external fun version(): Int

    /** Loads a recognizer (.tzf) and Silero VAD, unpacked; throws IllegalStateException with tinyasr's reason. */
    @JvmStatic external fun load(asrPath: String, vadPath: String): Long

    @JvmStatic external fun free(models: Long)

    /** Mono 16 kHz audio in one language of the model: UTF-8 JSON, an array of word arrays. */
    @JvmStatic external fun transcribe(models: Long, language: String, pcm: FloatArray): ByteArray

    @JvmStatic external fun lidLoad(lid: ByteArray, vad: ByteArray): Long

    @JvmStatic external fun lidFree(lid: Long)

    /** Which of the comma-separated [candidates] is spoken: "code probability speechSeconds", null without speech. */
    @JvmStatic external fun lidDetect(lid: Long, pcm: FloatArray, candidates: String): String?
}
