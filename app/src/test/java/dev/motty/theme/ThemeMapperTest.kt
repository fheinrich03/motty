package dev.motty.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeMapperTest {
    private fun tokens(text: String, id: String = "test") =
        ThemeMapper.tokens(id, id, GhosttyThemeParser.parse(text)!!)

    @Test
    fun theUiTakesItsBackgroundAndTextFromTheTerminal() {
        val mocha = tokens(ThemeFixtures.CATPPUCCIN_MOCHA)
        assertEquals(0x1E1E2E, mocha.ui.background)
        assertEquals(0x1E1E2E, mocha.ui.terminalBackdrop)
        assertEquals(0xCDD6F4, mocha.ui.text)
    }

    @Test
    fun surfacesStepAwayFromTheBackgroundTowardsTheText() {
        val ui = tokens(ThemeFixtures.CATPPUCCIN_MOCHA).ui
        val steps = listOf(ui.background, ui.card, ui.raised, ui.high).map { Colors.luminance(it) }
        assertEquals("each surface is lighter than the one below on a dark theme", steps.sorted(), steps)
        assertTrue(Colors.luminance(ui.textSecondary) < Colors.luminance(ui.text))
        assertTrue(Colors.luminance(ui.textTertiary) < Colors.luminance(ui.textSecondary))
    }

    @Test
    fun surfacesGetDarkerOnALightTheme() {
        val ui = tokens(ThemeFixtures.CATPPUCCIN_LATTE).ui
        val steps = listOf(ui.background, ui.card, ui.raised, ui.high).map { Colors.luminance(it) }
        assertEquals(steps.sortedDescending(), steps)
    }

    @Test
    fun accentAndStatusColoursAreAnsiColours() {
        val mocha = tokens(ThemeFixtures.CATPPUCCIN_MOCHA)
        assertEquals("blue", 0x89B4FA, mocha.ui.accent)
        assertEquals("red", 0xF38BA8, mocha.ui.destructive)
        assertEquals("yellow", 0xF9E2AF, mocha.ui.attention)
        assertEquals("green", 0xA6E3A1, mocha.ui.ok)
    }

    @Test
    fun textOnTheAccentIsReadable() {
        for (text in listOf(ThemeFixtures.CATPPUCCIN_MOCHA, ThemeFixtures.CATPPUCCIN_LATTE)) {
            val ui = tokens(text).ui
            assertTrue(Colors.contrast(ui.accent, ui.onAccent) >= 4.5)
        }
    }

    @Test
    fun anAccentThatVanishesIntoTheBackgroundIsReplaced() {
        // Blue (4) and bright blue (12) equal the background; the next candidate that shows is used.
        val invisibleBlue = ThemeFixtures.MINIMAL
            .replace("palette = 4=#282828", "palette = 4=#101010")
            .replace("palette = 12=#787878", "palette = 12=#101010")
        val ui = tokens(invisibleBlue).ui
        assertNotEquals(0x101010, ui.accent)
        assertTrue(Colors.contrast(ui.accent, ui.background) >= 3.0)
    }

    @Test
    fun anExplicitAccentWins() {
        val terminal = GhosttyThemeParser.parse(ThemeFixtures.CATPPUCCIN_MOCHA)!!
        assertEquals(0x00FF00, ThemeMapper.ui(terminal, accent = 0x00FF00).accent)
    }

    @Test
    fun lightAndDarkAreToldApartByTheBackground() {
        assertFalse(tokens(ThemeFixtures.CATPPUCCIN_MOCHA).isLight)
        assertTrue(tokens(ThemeFixtures.CATPPUCCIN_LATTE).isLight)
        assertFalse(BuiltInThemes.dark.isLight)
        assertTrue(BuiltInThemes.light.isLight)
    }

    @Test
    fun theBuiltInDarkThemeKeepsMottysOriginalColours() {
        val ui = BuiltInThemes.dark.ui
        assertEquals(0x010102, ui.background)
        assertEquals(0x121416, ui.card)
        assertEquals(0x00FF00, ui.accent)
        assertEquals(0xFF4D4F, ui.destructive)
        assertEquals(0x1B1C1E, ui.terminalBackdrop)
    }

    @Test
    fun paletteHasTheSixteenThemeColoursThenTheXtermCubeAndGreys() {
        val palette = BuiltInThemes.dark.terminal.palette
        assertEquals(256, palette.size)
        assertEquals(BuiltInThemes.dark.terminal.ansi[5], palette[5])
        assertEquals(0x000000, palette[16])
        assertEquals(0x00005F, palette[17])
        assertEquals(0xFFFFFF, palette[231])
        assertEquals(0x080808, palette[232])
        assertEquals(0xEEEEEE, palette[255])
    }

    @Test
    fun blendMovesAChannelAtATime() {
        assertEquals(0x808080, Colors.blend(0x000000, 0xFFFFFF, 0.5f))
        assertEquals(0x102030, Colors.blend(0x102030, 0xFFFFFF, 0f))
        assertEquals(0xFFFFFF, Colors.blend(0x102030, 0xFFFFFF, 1f))
    }
}
