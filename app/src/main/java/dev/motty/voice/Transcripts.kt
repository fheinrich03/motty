package dev.motty.voice

import org.json.JSONArray

/** Turns tinyasr's word lists into the text dictation inserts. */
object TranscriptText {
    /**
     * [json] is what [TinyAsrNative.transcribe] returns: an array of word arrays, each word
     * {"text", "start", "end", "join"?}. Words are joined by a space unless "join" is true.
     */
    fun fromJson(json: String): String {
        val builder = StringBuilder()
        val pieces = JSONArray(json)
        for (i in 0 until pieces.length()) {
            val words = pieces.getJSONArray(i)
            for (j in 0 until words.length()) {
                val word = words.getJSONObject(j)
                val text = word.optString("text")
                if (text.isEmpty()) continue
                if (builder.isNotEmpty() && !word.optBoolean("join")) builder.append(' ')
                builder.append(text)
            }
        }
        return clean(builder.toString())
    }

    /**
     * tinyasr ends the last word with "..." when it thinks the speaker was cut off mid-thought.
     * Stopping the recording is the user's choice, so the dots go; line breaks never reach a
     * terminal, where they would press Enter.
     */
    fun clean(text: String): String = text
        .replace(Regex("\\s+"), " ")
        .trim()
        .removeSuffix("...")
        .removeSuffix("…")
        .trimEnd()
}

/** What tinylid heard: [code] with probability [probability] after [speechSeconds] of speech. */
data class Detection(val code: String, val probability: Float, val speechSeconds: Float) {
    companion object {
        /** Parses [TinyAsrNative.lidDetect]'s "code probability seconds". */
        fun parse(text: String?): Detection? {
            val parts = text?.trim()?.split(' ') ?: return null
            if (parts.size != 3) return null
            val probability = parts[1].toFloatOrNull() ?: return null
            val seconds = parts[2].toFloatOrNull() ?: return null
            return Detection(parts[0], probability, seconds)
        }
    }
}

/** The language a recording is recognized in; [sure] decides whether it becomes the next fallback. */
data class LanguageChoice(val code: String, val sure: Boolean)

/**
 * Automatic language, as tinyasr's INTEGRATION.md recommends: tinylid always names a candidate,
 * even when it is unsure, so its answer counts only from a probability that depends on how much
 * speech it heard (the web demo's values), and a weak guess falls back to the last sure language.
 */
object AutoLanguage {
    /** Candidates for tinylid, most likely first: the languages Settings › Voice offers. */
    val candidates: List<String> = VoiceLanguage.entries.mapNotNull { it.code }

    /** Below this, even a final guess is ignored. */
    const val MIN_GUESS = 0.4f

    /** How sure tinylid must be after [speechSeconds] of speech for the answer to carry over. */
    fun sureThreshold(speechSeconds: Float): Float = when {
        speechSeconds < 2f -> 0.85f
        speechSeconds < 5f -> 0.75f
        else -> 0.6f
    }

    fun choose(detection: Detection?, fallback: String): LanguageChoice {
        if (detection == null || detection.code !in candidates) return LanguageChoice(fallback, sure = false)
        if (detection.probability >= sureThreshold(detection.speechSeconds)) return LanguageChoice(detection.code, sure = true)
        if (detection.probability >= MIN_GUESS) return LanguageChoice(detection.code, sure = false)
        return LanguageChoice(fallback, sure = false)
    }
}
