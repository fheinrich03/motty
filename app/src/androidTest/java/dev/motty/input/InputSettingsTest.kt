package dev.motty.input

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class InputSettingsTest {
    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "input-settings-test").apply {
        deleteRecursively()
        mkdirs()
    }

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun roundTripsThroughTheFile() {
        val toolbar = InputSettings().toolbar.reversed().map { it.copy(visible = it.key == QuickKey.ESC) }
        val settings = InputSettings(
            toolbar = toolbar,
            dpad = DpadSide.LEFT,
            tmuxPrefix = "C-a",
            volumeKeys = false,
            volumeUp = null,
            volumeDown = QuickKey.UP,
            shortcuts = listOf(Shortcut("Compact", "\"/compact\" Enter")),
            panelGroup = "codex",
        )
        InputSettingsRepository(dir).save(settings)
        assertEquals(settings, InputSettingsRepository(dir).load())
    }

    @Test
    fun startsWithDefaults() {
        val settings = InputSettingsRepository(dir).load()
        assertEquals(InputSettings(), settings)
        assertEquals(listOf(KeyNotation.parsePrefix("C-b")), settings.prefixSteps)
        assertEquals(QuickKey.CTRL, settings.volumeDown)
    }

    @Test
    fun fallsBackToDefaultsForACorruptFile() {
        File(dir, "input-settings.json").writeText("{not json")
        assertEquals(InputSettings(), InputSettingsRepository(dir).load())
    }

    @Test
    fun readsLeniently() {
        val json = JSONObject()
            .put("toolbar", JSONArray().put(JSONObject().put("key", "GONE")).put(JSONObject().put("key", "TAB").put("visible", false)))
            .put("tmuxPrefix", "not a key")
            .put("volumeUp", JSONObject.NULL)
            .put("volumeDown", "PIPE")
        val settings = InputSettings.fromJson(json)
        assertEquals(ToolbarEntry(QuickKey.TAB, false), settings.toolbar.first())
        assertEquals(QuickKey.entries.size, settings.toolbar.size)
        assertEquals(InputSettings.DEFAULT_PREFIX, settings.tmuxPrefix)
        assertNull(settings.volumeUp)
        assertEquals(QuickKey.CTRL, settings.volumeDown)
    }
}
