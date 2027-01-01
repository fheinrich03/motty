package dev.motty.voice

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * The whole dictation path on a device except the microphone: the pinned models are downloaded
 * from Hugging Face by the app's own downloader (checksum, unpack), tinylid picks the language and
 * tinyasr recognizes two short public-domain LibriVox clips (test assets, see THIRD_PARTY_NOTICES.md).
 */
@RunWith(AndroidJUnit4::class)
class TinyAsrRecognizerTest {
    @Test
    fun recognizesEnglishAndGermanWithAutomaticLanguage() {
        val english = engine.transcribe(clip("librivox-en.wav"), VoiceLanguage.AUTO, fallback = "de")
        assertEquals("en", english.language.code)
        assertContains(english.text, "librivox", "recording", "public domain")

        val german = engine.transcribe(clip("librivox-de.wav"), VoiceLanguage.AUTO, fallback = "en")
        assertEquals("de", german.language.code)
        assertContains(german.text, "librivox", "aufnahme")
    }

    @Test
    fun aChosenLanguageSkipsDetection() {
        val english = engine.transcribe(clip("librivox-en.wav"), VoiceLanguage.ENGLISH, fallback = "de")
        assertEquals(LanguageChoice("en", sure = true), english.language)
        assertContains(english.text, "librivox")
        assertTrue("no cut-off dots: ${english.text}", !english.text.endsWith("..."))
    }

    /** Dictation's own recording loop, fed from a clip instead of the microphone. */
    @Test
    fun dictationRecordsUntilStoppedAndHandsOverTheText() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AppSettings.init(context)
        AppSettings.voiceLanguage.value = VoiceLanguage.AUTO.ordinal
        val clipSource = ClipSource(clip("librivox-de.wav"))
        Dictation.source = { clipSource }
        Dictation.engine = { engine }
        val text = AtomicReference<String>()
        val done = CountDownLatch(1)
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                Dictation.start(context, "test", onText = { text.set(it); done.countDown() }, onError = { text.set("error: $it"); done.countDown() })
            }
            assertTrue("the clip was never read to its end", clipSource.finished.await(30, TimeUnit.SECONDS))
            InstrumentationRegistry.getInstrumentation().runOnMainSync { Dictation.stop() }
            assertTrue("no transcript", done.await(60, TimeUnit.SECONDS))
            assertContains(text.get(), "librivox", "aufnahme")
        } finally {
            Dictation.source = { MicrophoneSource(it.applicationContext) }
            Dictation.engine = { VoiceModels.engine(it) }
            AppSettings.voiceLanguage.reset()
            AppSettings.voiceFallback.reset()
        }
    }

    /** Plays [pcm] in 100 ms chunks at about real time, then silence. */
    private class ClipSource(private val pcm: FloatArray) : AudioSource {
        private var position = 0
        val finished = CountDownLatch(1)

        override fun start() = Unit

        override fun read(buffer: FloatArray): Int {
            Thread.sleep(20)
            val count = minOf(buffer.size, pcm.size - position)
            if (count <= 0) {
                finished.countDown()
                buffer.fill(0f)
                return buffer.size
            }
            pcm.copyInto(buffer, 0, position, position + count)
            position += count
            return count
        }

        override fun stop() = Unit
    }

    private fun assertContains(text: String, vararg words: String) {
        for (word in words) assertTrue("\"$word\" not in \"$text\"", text.lowercase().contains(word))
    }

    companion object {
        private lateinit var engine: TinyAsrEngine

        @BeforeClass
        @JvmStatic
        fun downloadModels() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val store = ModelStore(File(context.cacheDir, "asr-test"), HttpModelFetcher())
            val states = mutableListOf<DownloadState>()
            val result = store.install(AsrModels.filesFor(VoiceLanguage.AUTO), { states += it })
            assertEquals("download: $result", DownloadState.Ready, result)
            assertTrue(AsrModels.all.all(store::isInstalled))
            engine = TinyAsrEngine(store)
        }

        /** A 16-bit mono 16 kHz WAV from the test assets as floats. */
        fun clip(name: String): FloatArray {
            val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("voice/$name").use { it.readBytes() }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var position = 12
            while (position + 8 <= bytes.size) {
                val id = String(bytes, position, 4, Charsets.US_ASCII)
                val length = buffer.getInt(position + 4)
                if (id == "data") {
                    return FloatArray(length / 2) { buffer.getShort(position + 8 + it * 2) / 32768f }
                }
                position += 8 + length + (length and 1)
            }
            error("no data chunk in $name")
        }
    }
}
