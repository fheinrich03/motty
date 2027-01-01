package dev.motty.data

import android.content.Context
import androidx.core.content.edit

/**
 * What Home shows, picked with the switch in its bottom bar: only agents (Inbox), hosts with their
 * sessions, terminals and agents (Spaces), or only the terminals (Terminals).
 */
enum class HomeView(val label: String) {
    INBOX("Inbox"),
    SPACES("Spaces"),
    TERMINALS("Terminals"),
    ;

    companion object {
        /** A saved view, or the Home style of older versions: Agent-focused was Spaces, Terminal-focused Terminals. */
        fun fromName(name: String?): HomeView? = entries.firstOrNull { it.name == name } ?: when (name) {
            "AGENT" -> SPACES
            "TERMINAL" -> TERMINALS
            else -> null
        }
    }
}

/** Small UI choices that survive a restart. */
class UiPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)

    var homeView: HomeView
        get() = HomeView.fromName(prefs.getString(HOME_VIEW, null)) ?: HomeView.fromName(prefs.getString(LEGACY_HOME_STYLE, null)) ?: HomeView.SPACES
        set(value) = prefs.edit { putString(HOME_VIEW, value.name) }

    private companion object {
        const val HOME_VIEW = "homeView"
        const val LEGACY_HOME_STYLE = "homeStyle"
    }
}
