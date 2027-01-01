package dev.motty.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.motty.MainActivity
import dev.motty.MottyViewModel
import dev.motty.nav.Route
import dev.motty.ui.Screenshots
import dev.motty.ui.design.MottyColors
import dev.motty.ui.settings.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The theme picker downloads a theme on a tap, applies it to the whole UI, keeps the choice and works offline. */
@RunWith(AndroidJUnit4::class)
class ThemePickerTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val model: MottyViewModel get() = ViewModelProvider(rule.activity)[MottyViewModel::class.java]

    @Before
    fun libraryWithoutGitHub() {
        Themes.init(InstrumentationRegistry.getInstrumentation().targetContext)
        Themes.useFetcher(FakeThemeLibrary.online)
    }

    @After
    fun backToTheBuiltInTheme() {
        rule.runOnUiThread {
            Themes.select(ThemeSlot.SINGLE, BuiltInThemes.dark)
            Themes.followSystem = false
            Themes.downloaded().forEach { Themes.removeDownload(it.id) }
            model.nav.home()
        }
        Themes.useFetcher(HttpTextFetcher)
    }

    private fun show(route: Route) {
        rule.runOnUiThread {
            model.nav.home()
            model.nav.push(route)
        }
        rule.waitForIdle()
    }

    private fun waitForTag(tag: String) = rule.waitUntil(WAIT_MS) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun tappingALibraryThemeDownloadsItAndRecolorsTheApp() {
        assertEquals(BuiltInThemes.dark.ui.background or OPAQUE, MottyColors.background.toArgb())
        show(Route.ThemePicker(ThemeSlot.SINGLE))
        waitForTag("theme-library-TokyoNight")
        Screenshots.take("theme-picker-before")

        rule.onNodeWithTag("theme-library-TokyoNight").performClick()
        rule.waitUntil(WAIT_MS) { Themes.current.name == "TokyoNight" }
        rule.waitForIdle()

        assertEquals(Color(FakeThemeLibrary.TOKYO_NIGHT_BACKGROUND or OPAQUE), MottyColors.background)
        assertEquals("the accent is Tokyo Night's blue", Color(0x7AA2F7 or OPAQUE), MottyColors.accent)
        // It moved from the library to the downloaded themes and is the one in use.
        rule.onNodeWithTag("theme-row-TokyoNight").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTag("theme-library-TokyoNight").fetchSemanticsNodes().size)
        Screenshots.take("theme-picker-tokyonight")

        show(Route.SettingsPage(Page.APPEARANCE))
        rule.onNodeWithText("TokyoNight").assertIsDisplayed()
        Screenshots.take("theme-appearance-tokyonight")
    }

    @Test
    fun theChoiceIsKeptInSharedPreferences() {
        rule.runOnUiThread { Themes.select(ThemeSlot.SINGLE, Themes.download("Catppuccin Mocha")) }
        val prefs = rule.activity.getSharedPreferences("theme", Context.MODE_PRIVATE)
        assertEquals(Themes.downloaded().single().id, prefs.getString("theme.single", null))
        assertEquals("Catppuccin Mocha", Themes.current.name)
        assertEquals(Color(FakeThemeLibrary.MOCHA_BACKGROUND or OPAQUE), MottyColors.background)
    }

    @Test
    fun offlineThePickerListsOnlyDownloadedThemes() {
        rule.runOnUiThread { Themes.select(ThemeSlot.SINGLE, Themes.download("Catppuccin Mocha")) }
        Themes.useFetcher(FakeThemeLibrary.offline)
        show(Route.ThemePicker(ThemeSlot.SINGLE))
        waitForTag("theme-offline")

        rule.onNodeWithTag("theme-row-Catppuccin Mocha").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTag("theme-library-TokyoNight").fetchSemanticsNodes().size)
        Screenshots.take("theme-picker-offline")
    }

    @Test
    fun followSystemShowsOnePickerPerLightness() {
        rule.runOnUiThread { Themes.followSystem = true }
        show(Route.SettingsPage(Page.APPEARANCE))
        rule.onNodeWithText("Dark theme").assertIsDisplayed()
        rule.onNodeWithText("Light theme").assertIsDisplayed()
        Screenshots.take("theme-appearance-follow-system")
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
        const val WAIT_MS = 10_000L
    }
}
