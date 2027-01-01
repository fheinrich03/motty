package dev.motty.theme

/** The few values the theme choice needs from a key-value store; shared preferences in the app. */
interface KeyValueStore {
    fun getString(key: String): String?

    fun putString(key: String, value: String)

    fun getBoolean(key: String, default: Boolean): Boolean

    fun putBoolean(key: String, value: Boolean)
}

/** Where a theme is chosen: one theme, or one for a dark and one for a light system. */
enum class ThemeSlot { SINGLE, DARK, LIGHT }

/**
 * Which theme is on. A theme is stored by id only, so a theme that is not there any more (the
 * cache was cleared, or the choice came from another phone) falls back to the built-in one.
 */
class ThemeChoice(private val store: KeyValueStore) {
    /** On: the dark slot is used while the system is dark, the light slot while it is light. */
    var followSystem: Boolean
        get() = store.getBoolean(FOLLOW_SYSTEM, false)
        set(value) = store.putBoolean(FOLLOW_SYSTEM, value)

    fun id(slot: ThemeSlot): String = store.getString(key(slot)) ?: defaultId(slot)

    fun select(slot: ThemeSlot, id: String) = store.putString(key(slot), id)

    /** The id that is on, given whether the system is dark. */
    fun activeId(systemDark: Boolean): String = id(activeSlot(systemDark))

    fun activeSlot(systemDark: Boolean): ThemeSlot = when {
        !followSystem -> ThemeSlot.SINGLE
        systemDark -> ThemeSlot.DARK
        else -> ThemeSlot.LIGHT
    }

    private fun key(slot: ThemeSlot) = "theme.${slot.name.lowercase()}"

    companion object {
        private const val FOLLOW_SYSTEM = "theme.followSystem"

        fun defaultId(slot: ThemeSlot) = if (slot == ThemeSlot.LIGHT) BuiltInThemes.LIGHT_ID else BuiltInThemes.DARK_ID
    }
}
