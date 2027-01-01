package dev.motty.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.data.HomeStyle
import dev.motty.features.agents.AgentKind
import dev.motty.nav.Route
import dev.motty.nav.Sheet
import dev.motty.ui.design.MottyTheme
import dev.motty.ui.design.ROW_TITLE_TAG
import dev.motty.ui.settings.HomeSettingsScreen
import dev.motty.ui.settings.Page
import dev.motty.ui.settings.PageActions
import dev.motty.ui.settings.PageSectionsView
import dev.motty.ui.settings.SettingsScreen
import dev.motty.ui.settings.TransferScreen
import dev.motty.ui.settings.pageSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings on a narrow phone: no row label is squeezed to a letter per line by its value or its
 * "Not active yet" pill, and the Chief's agent names keep one line whichever is chosen.
 */
@RunWith(AndroidJUnit4::class)
class NarrowSettingsTest {
    @get:Rule
    val rule = createComposeRule()

    private object NoActions : PageActions {
        override fun open(route: Route) = Unit

        override fun openSheet(sheet: Sheet) = Unit

        override fun openPush() = Unit

        override fun openAbout() = Unit

        override fun openUrl(url: String) = Unit

        override fun copyDiagnostics() = Unit

        override fun toast(text: String) = Unit
    }

    private enum class Screen { ROOT, HOME, TRANSFER }

    @Test
    fun rowLabelsKeepWholeWordsOnEveryPage() {
        var page by mutableStateOf<Page?>(null)
        var screen by mutableStateOf(Screen.ROOT)
        rule.setContent {
            MottyTheme {
                Box(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(NARROW)) {
                    val current = page
                    when {
                        current != null -> Column(Modifier.verticalScroll(rememberScrollState())) { PageSectionsView(pageSections(current), NoActions) }
                        screen == Screen.ROOT -> SettingsScreen(hostCount = 12, keyCount = 3, onOpen = {}, onBack = {}, startValue = "Terminal-focused")
                        screen == Screen.HOME -> HomeSettingsScreen(HomeStyle.AGENT, onStyle = {}, onBack = {})
                        else -> TransferScreen(onImported = {}, onBack = {})
                    }
                }
            }
        }
        for (shown in Screen.entries) {
            rule.runOnIdle { screen = shown }
            assertTitlesReadable(shown.name)
        }
        for (shown in Page.entries) {
            rule.runOnIdle { page = shown }
            assertTitlesReadable(shown.title)
        }
    }

    @Test
    fun chiefAgentNamesStayOnOneLine() {
        var chosen by mutableStateOf(AgentKind.CLAUDE)
        rule.setContent {
            MottyTheme { Box(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(NARROW)) { ChiefAgentChooser(chosen, onSelect = { chosen = it }) } }
        }
        val widths = AgentKind.entries.associateWith { mutableSetOf<Int>() }
        for (selected in AgentKind.entries) {
            rule.runOnIdle { chosen = selected }
            rule.waitForIdle()
            for (option in AgentKind.entries) {
                val node = rule.onNode(hasTestTag("chief-agent-${option.name}"), useUnmergedTree = true).fetchSemanticsNode()
                val layout = layoutOf(node)
                assertEquals("${option.label} with ${selected.label} chosen", 1, layout.lineCount)
                assertFalse("${option.label} cut off with ${selected.label} chosen", layout.isLineEllipsized(0))
                widths.getValue(option) += node.size.width
            }
        }
        // Choosing a card must not take room from any name
        widths.forEach { (option, seen) -> assertEquals("${option.label} changed width: $seen", 1, seen.size) }
    }

    private fun assertTitlesReadable(where: String) {
        rule.waitForIdle()
        val titles = rule.onAllNodes(hasTestTag(ROW_TITLE_TAG), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("no rows on $where", titles.isNotEmpty())
        for (node in titles) {
            val layout = layoutOf(node)
            val text = layout.layoutInput.text.text
            // A squeezed label shows a letter or two per line; real wrapping keeps words
            val charsPerLine = text.length.toFloat() / layout.lineCount
            assertTrue("\"$text\" on $where has ${layout.lineCount} lines", charsPerLine >= minOf(text.length, MIN_CHARS_PER_LINE))
        }
    }

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    private companion object {
        // A small phone, whatever the emulator's own width (the CI one has 320 dp)
        val NARROW = 360.dp
        const val MIN_CHARS_PER_LINE = 8
    }
}
