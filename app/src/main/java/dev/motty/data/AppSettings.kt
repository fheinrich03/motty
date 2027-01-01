package dev.motty.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.edit

/**
 * The settings that change what motty does, persisted in shared preferences and observable by
 * Compose. Settings pages bind their rows to these; a row without one has no effect yet.
 */
object AppSettings {
    private var prefs: SharedPreferences? = null
    private val values = mutableStateMapOf<String, Any>()

    /** Loads the saved values once per process; [dev.motty.MottyApplication] calls it first. */
    fun init(context: Context) {
        if (prefs != null) return
        val loaded = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs = loaded
        loaded.all.forEach { (key, value) -> if (value != null) values[key] = value }
    }

    internal fun read(key: String): Any? = values[key]

    internal fun write(key: String, value: Any) {
        values[key] = value
        prefs?.edit {
            when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                else -> error("Unsupported setting type for $key")
            }
        }
    }

    internal fun clear(key: String) {
        values.remove(key)
        prefs?.edit { remove(key) }
    }

    /** Every changed setting with its stored value (Boolean or Int), for an export. */
    fun snapshot(): Map<String, Any> = values.filterValues { it is Boolean || it is Int }.toMap()

    /** Replaces all settings with [saved], as [snapshot] returned them on another device. */
    fun replaceAll(saved: Map<String, Any>) {
        (values.keys - saved.keys).forEach(::clear)
        saved.forEach { (key, value) -> if (value is Boolean || value is Int) write(key, value) }
    }

    /** Settings › Chat View › Show as Chat: Claude Code sessions open in Chat View. */
    val showAsChat = BoolSetting("chat.showAsChat", false)
    val expandThinking = BoolSetting("chat.expandThinking", false)
    val toolCalls = ChoiceSetting("chat.toolCalls", listOf("Show all", "Hide successful", "Hide all"))
    val chatTextSize = ChoiceSetting("font.chatSize", listOf("14", "15", "16", "18"), default = 2)
    val terminalTextSize = ChoiceSetting("font.terminalSize", listOf("12", "13", "14", "16"), default = 1)

    /** Settings › Terminal › Scroll speed: terminal rows per finger distance, 1× is one row per text line. */
    val scrollSpeed = ChoiceSetting("terminal.scrollSpeed", listOf("0.5×", "1×", "1.5×", "2×"), default = 1)

    /** What tapping an agent opens; the options are [dev.motty.ui.home.TapOpens]. */
    val tapOpens = ChoiceSetting("notif.tapOpens", listOf("Details first", "Straight to the session", "Smart", "Home"), default = 2)
    val reopenOnStart = BoolSetting("adv.reopen", true)
    val chiefButton = BoolSetting("home.chief", true)
    val headerDevices = BoolSetting("home.iconDevices", true)
    val headerWebServers = BoolSetting("home.iconWeb", true)
    val headerInbox = BoolSetting("home.iconInbox", true)

    /** Settings › Home › Keep screen on: the display stays on while Home is open. */
    val keepScreenOn = BoolSetting("home.keepScreenOn", false)

    /** Settings › Voice › Language: the options are [dev.motty.voice.VoiceLanguage], in order. */
    val voiceLanguage = ChoiceSetting("voice.language", dev.motty.voice.VoiceLanguage.entries.map { it.label })

    /** Settings › Voice › Auto send: press Enter after inserting the transcript. */
    val voiceAutoSend = BoolSetting("voice.autoSend", false)

    /**
     * The language Automatic falls back to when tinylid is unsure: the last one it was sure of,
     * at first the phone's language if it is German, else English.
     */
    val voiceFallback = ChoiceSetting(
        "voice.fallback",
        listOf("en", "de"),
        default = if (java.util.Locale.getDefault().language == "de") 1 else 0,
    )

    /** Settings › Updates › Snapshots: list and install the unstable builds of main too. */
    val snapshotUpdates = BoolSetting("updates.snapshots", false)

    const val TOOL_CALLS_ALL = 0
    const val TOOL_CALLS_HIDE_SUCCESSFUL = 1
    const val TOOL_CALLS_HIDE_ALL = 2
}

/** An on/off setting; reading [value] in a composable recomposes it on change. */
class BoolSetting(val key: String, val default: Boolean) {
    var value: Boolean
        get() = AppSettings.read(key) as? Boolean ?: default
        set(value) = AppSettings.write(key, value)

    fun reset() = AppSettings.clear(key)
}

/** One of [options], stored as its index. */
class ChoiceSetting(val key: String, val options: List<String>, val default: Int = 0) {
    var value: Int
        get() = (AppSettings.read(key) as? Int)?.takeIf { it in options.indices } ?: default
        set(value) = AppSettings.write(key, value)

    val label: String get() = options[value]

    fun reset() = AppSettings.clear(key)
}
