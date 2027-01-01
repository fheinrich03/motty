package dev.motty.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Text cleanup and the Automatic language rules, without the native library. */
class TranscriptsTest {
    @Test
    fun dropsTheCutOffDotsAndLineBreaks() {
        assertEquals("in the public domain", TranscriptText.clean("in the public domain..."))
        assertEquals("Hallo Welt", TranscriptText.clean("  Hallo\nWelt… "))
        assertEquals("Wait. Go on.", TranscriptText.clean("Wait.\n\nGo on."))
        assertEquals("", TranscriptText.clean("   "))
    }

    @Test
    fun parsesWhatTinylidReports() {
        assertEquals(Detection("de", 0.631f, 6.2f), Detection.parse("de 0.6310 6.200"))
        assertNull(Detection.parse(null))
        assertNull(Detection.parse("de"))
        assertNull(Detection.parse("de x 1.0"))
    }

    @Test
    fun aSureAnswerWinsAndCarriesOver() {
        assertEquals(LanguageChoice("de", sure = true), AutoLanguage.choose(Detection("de", 0.9f, 1f), fallback = "en"))
        assertEquals(LanguageChoice("de", sure = true), AutoLanguage.choose(Detection("de", 0.76f, 3f), fallback = "en"))
        assertEquals(LanguageChoice("en", sure = true), AutoLanguage.choose(Detection("en", 0.61f, 8f), fallback = "de"))
    }

    @Test
    fun aWeakGuessIsUsedOnceButDoesNotCarryOver() {
        // 0.7 after one second of speech is not sure enough (0.85), but above the 0.4 floor.
        assertEquals(LanguageChoice("de", sure = false), AutoLanguage.choose(Detection("de", 0.7f, 1f), fallback = "en"))
    }

    @Test
    fun noSpeechOrAnUnsureAnswerKeepsTheFallback() {
        assertEquals(LanguageChoice("en", sure = false), AutoLanguage.choose(null, fallback = "en"))
        assertEquals(LanguageChoice("de", sure = false), AutoLanguage.choose(Detection("en", 0.3f, 10f), fallback = "de"))
        assertEquals(LanguageChoice("en", sure = false), AutoLanguage.choose(Detection("fr", 0.99f, 10f), fallback = "en"))
    }

    @Test
    fun theThresholdFallsWithMoreSpeech() {
        assertEquals(0.85f, AutoLanguage.sureThreshold(0.5f))
        assertEquals(0.75f, AutoLanguage.sureThreshold(2f))
        assertEquals(0.6f, AutoLanguage.sureThreshold(5f))
        assertEquals(listOf("en", "de"), AutoLanguage.candidates)
    }
}
