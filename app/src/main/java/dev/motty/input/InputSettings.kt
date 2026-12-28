package dev.motty.input

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class DpadSide { OFF, LEFT, RIGHT }

data class ToolbarEntry(val key: QuickKey, val visible: Boolean)

/** How the toolbar, shortcut panel and volume keys behave. */
data class InputSettings(
    /** Every [QuickKey] once, in toolbar order. */
    val toolbar: List<ToolbarEntry> = defaultToolbar(),
    val dpad: DpadSide = DpadSide.RIGHT,
    val tmuxPrefix: String = DEFAULT_PREFIX,
    val volumeKeys: Boolean = true,
    /** Null leaves the button to the system volume. */
    val volumeUp: QuickKey? = QuickKey.ESC,
    val volumeDown: QuickKey? = QuickKey.CTRL,
    val shortcuts: List<Shortcut> = emptyList(),
    val panelGroup: String = Shortcuts.tmux.id,
) {
    /** The tmux prefix as steps for [KeyNotation.parse], falling back to C-b. */
    val prefixSteps: List<KeyStep>
        get() = listOf(KeyNotation.parsePrefix(tmuxPrefix) ?: KeyNotation.parsePrefix(DEFAULT_PREFIX)!!)

    val visibleKeys: List<QuickKey> get() = toolbar.filter { it.visible }.map { it.key }

    fun toJson(): JSONObject = JSONObject()
        .put("toolbar", JSONArray(toolbar.map { JSONObject().put("key", it.key.name).put("visible", it.visible) }))
        .put("dpad", dpad.name)
        .put("tmuxPrefix", tmuxPrefix)
        .put("volumeKeys", volumeKeys)
        .put("volumeUp", volumeUp?.name ?: JSONObject.NULL)
        .put("volumeDown", volumeDown?.name ?: JSONObject.NULL)
        .put("shortcuts", JSONArray(shortcuts.map { JSONObject().put("label", it.label).put("keys", it.keys) }))
        .put("panelGroup", panelGroup)

    companion object {
        const val DEFAULT_PREFIX = "C-b"

        fun defaultToolbar() = QuickKey.entries.map { ToolbarEntry(it, it !in QuickKey.hiddenByDefault) }

        /** Reads leniently: unknown keys are dropped, keys added in newer versions are appended. */
        fun fromJson(json: JSONObject): InputSettings {
            val defaults = InputSettings()
            val saved = json.optJSONArray("toolbar")?.let { array ->
                (0 until array.length()).mapNotNull { i ->
                    val entry = array.optJSONObject(i) ?: return@mapNotNull null
                    val key = quickKey(entry.optString("key")) ?: return@mapNotNull null
                    ToolbarEntry(key, entry.optBoolean("visible", true))
                }.distinctBy { it.key }
            }.orEmpty()
            val toolbar = saved + defaults.toolbar.filter { entry -> saved.none { it.key == entry.key } }
            val shortcuts = json.optJSONArray("shortcuts")?.let { array ->
                (0 until array.length()).mapNotNull { i ->
                    val entry = array.optJSONObject(i) ?: return@mapNotNull null
                    Shortcut(entry.optString("label"), entry.optString("keys")).takeIf { it.keys.isNotBlank() }
                }
            }.orEmpty()
            return InputSettings(
                toolbar = toolbar,
                dpad = runCatching { DpadSide.valueOf(json.optString("dpad")) }.getOrDefault(defaults.dpad),
                tmuxPrefix = json.optString("tmuxPrefix").takeIf { KeyNotation.parsePrefix(it) != null } ?: DEFAULT_PREFIX,
                volumeKeys = json.optBoolean("volumeKeys", defaults.volumeKeys),
                volumeUp = volumeKey(json, "volumeUp", defaults.volumeUp),
                volumeDown = volumeKey(json, "volumeDown", defaults.volumeDown),
                shortcuts = shortcuts,
                panelGroup = json.optString("panelGroup").ifBlank { defaults.panelGroup },
            )
        }

        private fun quickKey(name: String) = QuickKey.entries.firstOrNull { it.name == name }

        private fun volumeKey(json: JSONObject, field: String, default: QuickKey?): QuickKey? = when {
            !json.has(field) -> default
            json.isNull(field) -> null
            else -> quickKey(json.optString(field))?.takeIf { it in QuickKey.forVolume } ?: default
        }
    }
}

/** The input settings, stored as JSON in the app's private files. */
class InputSettingsRepository(dir: File) {
    private val file = AtomicFile(File(dir, "input-settings.json"))

    @Synchronized
    fun load(): InputSettings {
        if (!file.baseFile.exists()) return InputSettings()
        return runCatching { InputSettings.fromJson(JSONObject(file.readFully().decodeToString())) }
            .getOrDefault(InputSettings())
    }

    @Synchronized
    fun save(settings: InputSettings) {
        val stream = file.startWrite()
        try {
            stream.write(settings.toJson().toString().toByteArray())
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
}

/** The app's one copy of the input settings, observable by Compose. */
class InputSettingsStore private constructor(private val repository: InputSettingsRepository) {
    var settings by mutableStateOf(repository.load())
        private set

    fun update(transform: (InputSettings) -> InputSettings) {
        settings = transform(settings)
        repository.save(settings)
    }

    companion object {
        @Volatile
        private var instance: InputSettingsStore? = null

        fun get(context: Context): InputSettingsStore = instance ?: synchronized(this) {
            instance ?: InputSettingsStore(InputSettingsRepository(context.applicationContext.filesDir))
                .also { instance = it }
        }
    }
}
