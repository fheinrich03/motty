package dev.motty.voice

/**
 * The tinyasr model files dictation downloads, pinned to one revision of the official Hugging Face
 * repository (https://huggingface.co/TelegramMessenger/TinyASR) with their size and SHA-256, so a
 * file changed upstream is refused instead of loaded. They are made for [LIBRARY_VERSION], the
 * tinyasr_version() of the library native/build-tinyasr.sh builds; update both together.
 */
object AsrModels {
    const val LIBRARY_VERSION = 10
    const val REVISION = "e536ec4abc61625b162a37275b9bdb6b23c1cc5d"
    private const val BASE = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/$REVISION/models"

    /** Silero VAD: finds the speech, needed by every recognition. */
    val vad = ModelFile("silero_vad.onnx", 1_936_861, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13")

    /** tinylid: tells the spoken language apart, needed only for Automatic. */
    val lid = ModelFile("tinylid.bin", 3_877_996, "40237963d6012b31ac8a62a3efe887f0a1a1a07ed6dd99bf0b3e48b739029876")

    /** English, Russian and Ukrainian: the file models.json offers for "en". */
    val english = ModelFile("en-ru-uk.tzf", 33_400_935, "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53")

    /** French and German. */
    val german = ModelFile("fr-de.tzf", 32_274_593, "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226")

    val all: List<ModelFile> = listOf(vad, lid, english, german)

    fun url(file: ModelFile): String = "$BASE/${file.name}.gz"

    /** What dictation in [language] needs on the phone. */
    fun filesFor(language: VoiceLanguage): List<ModelFile> = when (language) {
        VoiceLanguage.AUTO -> listOf(vad, lid, english, german)
        VoiceLanguage.ENGLISH -> listOf(vad, english)
        VoiceLanguage.GERMAN -> listOf(vad, german)
    }

    /** The recognizer for a language code tinyasr takes. */
    fun recognizerFor(code: String): ModelFile = if (code == VoiceLanguage.GERMAN.code) german else english
}

/**
 * One downloadable file: [name] is its unpacked name, the download is "[name].gz" of [size] bytes
 * with the SHA-256 [sha256].
 */
data class ModelFile(val name: String, val size: Long, val sha256: String) {
    /** Stored under a name with the checksum, so a newly pinned file never mixes with an old one. */
    val storedName: String get() = "${sha256.take(12)}-$name"
}

/** Settings › Voice › Language; [code] is what tinyasr takes, null for Automatic. */
enum class VoiceLanguage(val label: String, val code: String?) {
    AUTO("Automatic", null),
    ENGLISH("English", "en"),
    GERMAN("German", "de"),
}
