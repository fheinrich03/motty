package dev.motty.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GhosttyThemeParserTest {
    @Test
    fun readsEveryColourOfACatppuccinTheme() {
        val colors = GhosttyThemeParser.parse(ThemeFixtures.CATPPUCCIN_MOCHA)!!
        assertEquals(0x1E1E2E, colors.background)
        assertEquals(0xCDD6F4, colors.foreground)
        assertEquals(0xF5E0DC, colors.cursor)
        assertEquals(0x1E1E2E, colors.cursorText)
        assertEquals(0xF5E0DC, colors.selectionBackground)
        assertEquals(0x1E1E2E, colors.selectionForeground)
        assertEquals(16, colors.ansi.size)
        assertEquals(0x45475A, colors.ansi[0])
        assertEquals(0xF38BA8, colors.ansi[1])
        assertEquals(0xA6ADC8, colors.ansi[15])
    }

    @Test
    fun fillsInWhatAThemeLeavesOut() {
        val colors = GhosttyThemeParser.parse(ThemeFixtures.MINIMAL)!!
        assertEquals("cursor follows the foreground", 0xE0E0E0, colors.cursor)
        assertEquals("the glyph under the cursor uses the background", 0x101010, colors.cursorText)
        assertEquals("selected text keeps the foreground", 0xE0E0E0, colors.selectionForeground)
        assertEquals(Colors.blend(0x101010, 0xE0E0E0, 0.25f), colors.selectionBackground)
    }

    @Test
    fun ignoresCommentsBlankLinesAndUnknownKeys() {
        val text = "# a comment\n\n" + ThemeFixtures.MINIMAL + "\nfont-family = JetBrains Mono\npalette = 100=#123456\nnot a setting\n"
        assertNotNull(GhosttyThemeParser.parse(text))
    }

    @Test
    fun toleratesWindowsLineEndingsAndSpacing() {
        val text = ThemeFixtures.CATPPUCCIN_MOCHA.replace(" = ", "=").replace("\n", "\r\n")
        assertEquals(0x1E1E2E, GhosttyThemeParser.parse(text)!!.background)
    }

    @Test
    fun rejectsAThemeWithoutBackgroundForegroundOrAllSixteenColours() {
        assertNull(GhosttyThemeParser.parse(ThemeFixtures.MINIMAL.replace("background = #101010", "")))
        assertNull(GhosttyThemeParser.parse(ThemeFixtures.MINIMAL.replace("foreground = #e0e0e0", "")))
        assertNull(GhosttyThemeParser.parse(ThemeFixtures.MINIMAL.lines().filterNot { it.startsWith("palette = 9=") }.joinToString("\n")))
        assertNull(GhosttyThemeParser.parse(""))
        assertNull(GhosttyThemeParser.parse("<html>Please log in to the Wi-Fi</html>"))
    }

    @Test
    fun rejectsAnUnreasonablyBigFile() {
        assertNull(GhosttyThemeParser.parse(ThemeFixtures.MINIMAL + "# " + "x".repeat(GhosttyThemeParser.MAX_CHARS)))
    }

    @Test
    fun aBrokenColourDoesNotCountAsSet() {
        val text = ThemeFixtures.MINIMAL.replace("background = #101010", "background = not-a-colour")
        assertNull(GhosttyThemeParser.parse(text))
        val cursor = ThemeFixtures.MINIMAL + "cursor-color = cell-foreground\n"
        assertEquals("a keyword falls back to the foreground", 0xE0E0E0, GhosttyThemeParser.parse(cursor)!!.cursor)
    }

    @Test
    fun parsesColourNotations() {
        assertEquals(0x1E1E2E, GhosttyThemeParser.parseColor("#1e1e2e"))
        assertEquals(0x1E1E2E, GhosttyThemeParser.parseColor("1E1E2E"))
        assertEquals(0xAABBCC, GhosttyThemeParser.parseColor("#abc"))
        assertNull(GhosttyThemeParser.parseColor("#12345"))
        assertNull(GhosttyThemeParser.parseColor("#gggggg"))
        assertNull(GhosttyThemeParser.parseColor("red"))
        assertNull(GhosttyThemeParser.parseColor(""))
    }
}
