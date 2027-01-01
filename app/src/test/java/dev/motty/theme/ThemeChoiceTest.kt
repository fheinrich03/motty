package dev.motty.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeChoiceTest {
    private class MapStore : KeyValueStore {
        val values = HashMap<String, Any>()

        override fun getString(key: String) = values[key] as String?

        override fun putString(key: String, value: String) {
            values[key] = value
        }

        override fun getBoolean(key: String, default: Boolean) = values[key] as Boolean? ?: default

        override fun putBoolean(key: String, value: Boolean) {
            values[key] = value
        }
    }

    @Test
    fun startsOnTheBuiltInThemes() {
        val choice = ThemeChoice(MapStore())
        assertFalse(choice.followSystem)
        assertEquals(BuiltInThemes.DARK_ID, choice.id(ThemeSlot.SINGLE))
        assertEquals(BuiltInThemes.DARK_ID, choice.id(ThemeSlot.DARK))
        assertEquals(BuiltInThemes.LIGHT_ID, choice.id(ThemeSlot.LIGHT))
        assertEquals(BuiltInThemes.DARK_ID, choice.activeId(systemDark = false))
    }

    @Test
    fun oneThemeIsUsedWhateverTheSystemLooksLike() {
        val choice = ThemeChoice(MapStore())
        choice.select(ThemeSlot.SINGLE, "lib-abc")
        assertEquals("lib-abc", choice.activeId(systemDark = true))
        assertEquals("lib-abc", choice.activeId(systemDark = false))
        assertEquals(ThemeSlot.SINGLE, choice.activeSlot(systemDark = false))
    }

    @Test
    fun followingTheSystemPicksTheSlotByItsLightness() {
        val choice = ThemeChoice(MapStore())
        choice.followSystem = true
        choice.select(ThemeSlot.DARK, "lib-night")
        choice.select(ThemeSlot.LIGHT, "lib-day")
        assertEquals("lib-night", choice.activeId(systemDark = true))
        assertEquals("lib-day", choice.activeId(systemDark = false))
        assertEquals(ThemeSlot.DARK, choice.activeSlot(systemDark = true))
        assertEquals(ThemeSlot.LIGHT, choice.activeSlot(systemDark = false))
    }

    @Test
    fun theChoiceSurvivesANewInstanceOnTheSameStore() {
        val store = MapStore()
        ThemeChoice(store).apply {
            followSystem = true
            select(ThemeSlot.LIGHT, "lib-day")
        }
        val reopened = ThemeChoice(store)
        assertTrue(reopened.followSystem)
        assertEquals("lib-day", reopened.id(ThemeSlot.LIGHT))
        assertEquals(BuiltInThemes.DARK_ID, reopened.id(ThemeSlot.DARK))
    }

    @Test
    fun builtInThemesAreFoundByIdAndOthersAreNot() {
        assertEquals("motty Dark", BuiltInThemes.byId(BuiltInThemes.DARK_ID)!!.name)
        assertEquals("motty Light", BuiltInThemes.byId(BuiltInThemes.LIGHT_ID)!!.name)
        assertEquals(null, BuiltInThemes.byId("lib-abc"))
    }
}
