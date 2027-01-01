package dev.motty.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.ui.design.MottyTheme
import dev.motty.ui.settings.UpdatesScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings › Updates has a refresh button in its top bar that turns into a spinner while it checks. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class UpdatesRefreshTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theTopBarOffersARefreshButtonOrItsSpinner() {
        rule.setContent { MottyTheme { UpdatesScreen(onBack = {}) } }
        // The screen checks GitHub when it opens: first the spinner, then the button (also offline, after the error).
        rule.waitUntilAtLeastOneExists(hasTestTag("updates-refresh"), 60_000)
        rule.onNodeWithContentDescription("Check for updates").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag("updates-refreshing") or hasTestTag("updates-refresh"), 10_000)
    }
}
