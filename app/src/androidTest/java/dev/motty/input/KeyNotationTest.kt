package dev.motty.input

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.motty.terminal.TerminalKey
import dev.motty.terminal.TerminalMods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeyNotationTest {
    private val prefix = listOf<KeyStep>(KeyStep.Text("b", TerminalMods.CTRL))

    @Test
    fun parsesNamedKeysWithModifiers() {
        assertEquals(listOf(KeyStep.Key(TerminalKey.TAB, TerminalMods.SHIFT)), KeyNotation.parse("S-Tab"))
        assertEquals(listOf(KeyStep.Key(TerminalKey.ESCAPE), KeyStep.Key(TerminalKey.ESCAPE)), KeyNotation.parse("esc Esc"))
        assertEquals(listOf(KeyStep.Key(TerminalKey.function(5))), KeyNotation.parse("F5"))
        assertEquals(listOf(KeyStep.Key(TerminalKey.SPACE, TerminalMods.CTRL)), KeyNotation.parse("C-Space"))
    }

    @Test
    fun parsesCharactersWithModifiers() {
        assertEquals(listOf(KeyStep.Text("c", TerminalMods.CTRL)), KeyNotation.parse("C-c"))
        assertEquals(listOf(KeyStep.Text("p", TerminalMods.ALT)), KeyNotation.parse("M-p"))
        assertEquals(listOf(KeyStep.Text("-", TerminalMods.CTRL)), KeyNotation.parse("C--"))
        assertEquals(listOf(KeyStep.Text("A")), KeyNotation.parse("S-a"))
    }

    @Test
    fun expandsThePrefix() {
        assertEquals(prefix + KeyStep.Text("c"), KeyNotation.parse("Prefix c", prefix))
        assertEquals(prefix + KeyStep.Text("\""), KeyNotation.parse("Prefix \\\"", prefix))
        assertNull(KeyNotation.parse("Prefix c"))
    }

    @Test
    fun parsesText() {
        assertEquals(listOf(KeyStep.Text("/compact"), KeyStep.Key(TerminalKey.ENTER)), KeyNotation.parse("/compact Enter"))
        assertEquals(listOf(KeyStep.Text("/model opus")), KeyNotation.parse("\"/model opus\""))
        assertEquals(listOf(KeyStep.Text("Enter")), KeyNotation.parse("\"Enter\""))
    }

    @Test
    fun rejectsInvalidNotation() {
        assertNull(KeyNotation.parse(""))
        assertNull(KeyNotation.parse("   "))
        assertNull(KeyNotation.parse("\"open"))
        assertNull(KeyNotation.parse("C-word"))
        assertNull(KeyNotation.parse("\"\""))
    }

    @Test
    fun acceptsOnlyOneKeyAsPrefix() {
        assertEquals(KeyStep.Text("a", TerminalMods.CTRL), KeyNotation.parsePrefix("C-a"))
        assertEquals(KeyStep.Key(TerminalKey.SPACE, TerminalMods.CTRL), KeyNotation.parsePrefix("C-Space"))
        assertNull(KeyNotation.parsePrefix("C-a b"))
        assertNull(KeyNotation.parsePrefix("abc"))
        assertNull(KeyNotation.parsePrefix("Prefix"))
    }

    @Test
    fun parsesEveryBuiltInShortcut() {
        for (group in Shortcuts.builtIn) {
            for (shortcut in group.shortcuts) {
                assertNotNull("${group.id}: ${shortcut.label} = ${shortcut.keys}", KeyNotation.parse(shortcut.keys, prefix))
            }
        }
        for (key in QuickKey.entries) {
            key.keys?.let { assertNotNull(key.name, KeyNotation.parse(it, prefix)) }
        }
    }
}
