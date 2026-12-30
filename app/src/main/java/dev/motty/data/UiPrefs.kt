package dev.motty.data

import android.content.Context
import androidx.core.content.edit

/** Which Home motty opens on: open terminals and hosts, or every agent by what needs you. */
enum class HomeStyle { TERMINAL, AGENT }

/** Small UI choices that survive a restart. */
class UiPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)

    var homeStyle: HomeStyle
        get() = HomeStyle.entries.firstOrNull { it.name == prefs.getString(HOME_STYLE, null) } ?: HomeStyle.TERMINAL
        set(value) = prefs.edit { putString(HOME_STYLE, value.name) }

    private companion object {
        const val HOME_STYLE = "homeStyle"
    }
}
