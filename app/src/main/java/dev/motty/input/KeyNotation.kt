package dev.motty.input

import dev.motty.terminal.TerminalKey
import dev.motty.terminal.TerminalMods
import dev.motty.terminal.TerminalSession

/** One step of a key sequence: a special key or text, each with modifiers. */
sealed interface KeyStep {
    data class Key(val key: Int, val mods: Int = 0) : KeyStep

    /** Text typed as is; with [mods], a single character such as the `b` of Ctrl+B. */
    data class Text(val text: String, val mods: Int = 0) : KeyStep
}

/**
 * Key sequences written as text, close to tmux key names. Tokens are separated by spaces:
 * - a named key (`Esc`, `Enter`, `Tab`, `BSpace`, `Up`, `PgUp`, `F5`, ...) or a single character,
 *   each with optional modifier prefixes `C-` (Ctrl), `M-` or `A-` (Alt) and `S-` (Shift): `C-b`, `S-Tab`;
 * - `Prefix`: the user's tmux prefix;
 * - text: `"/compact"` in quotes, or any other unquoted word such as `/help`.
 *
 * A backslash escapes the next character, so `\"` is a double quote.
 */
object KeyNotation {
    private const val PREFIX = "prefix"

    private val namedKeys: Map<String, Int> = buildMap {
        put("esc", TerminalKey.ESCAPE)
        put("escape", TerminalKey.ESCAPE)
        put("enter", TerminalKey.ENTER)
        put("return", TerminalKey.ENTER)
        put("tab", TerminalKey.TAB)
        put("bspace", TerminalKey.BACKSPACE)
        put("backspace", TerminalKey.BACKSPACE)
        put("del", TerminalKey.DELETE)
        put("delete", TerminalKey.DELETE)
        put("up", TerminalKey.UP)
        put("down", TerminalKey.DOWN)
        put("left", TerminalKey.LEFT)
        put("right", TerminalKey.RIGHT)
        put("home", TerminalKey.HOME)
        put("end", TerminalKey.END)
        put("pgup", TerminalKey.PAGE_UP)
        put("pageup", TerminalKey.PAGE_UP)
        put("ppage", TerminalKey.PAGE_UP)
        put("pgdn", TerminalKey.PAGE_DOWN)
        put("pagedown", TerminalKey.PAGE_DOWN)
        put("npage", TerminalKey.PAGE_DOWN)
        put("ins", TerminalKey.INSERT)
        put("insert", TerminalKey.INSERT)
        put("space", TerminalKey.SPACE)
        for (n in 1..12) put("f$n", TerminalKey.function(n))
    }

    /** The steps for [notation], with `Prefix` replaced by [prefix]; null if it is not valid. */
    fun parse(notation: String, prefix: List<KeyStep>? = null): List<KeyStep>? {
        val tokens = tokenize(notation) ?: return null
        if (tokens.isEmpty()) return null
        val steps = mutableListOf<KeyStep>()
        for (token in tokens) {
            if (token.quoted) {
                if (token.text.isEmpty()) return null
                steps += KeyStep.Text(token.text)
                continue
            }
            if (token.text.equals(PREFIX, ignoreCase = true)) {
                steps += prefix ?: return null
                continue
            }
            steps += parseKey(token.text) ?: return null
        }
        return steps
    }

    /** A tmux prefix must be one key, such as `C-b` or `C-Space`. */
    fun parsePrefix(notation: String): KeyStep? = parse(notation)?.singleOrNull()?.takeIf { step ->
        step is KeyStep.Key || (step is KeyStep.Text && step.text.codePointCount(0, step.text.length) == 1)
    }

    private fun parseKey(token: String): KeyStep? {
        var rest = token
        var mods = 0
        while (rest.length >= 3 && rest[1] == '-') {
            mods = mods or when (rest[0]) {
                'C', 'c' -> TerminalMods.CTRL
                'M', 'm', 'A', 'a' -> TerminalMods.ALT
                'S', 's' -> TerminalMods.SHIFT
                else -> break
            }
            rest = rest.substring(2)
        }
        namedKeys[rest.lowercase()]?.let { return KeyStep.Key(it, mods) }
        if (rest.codePointCount(0, rest.length) == 1) {
            // The terminal adds Shift itself for an upper case letter.
            val shifted = mods and TerminalMods.SHIFT != 0 && rest[0].isLetter()
            val text = if (shifted) rest.uppercase() else rest
            return KeyStep.Text(text, mods and TerminalMods.SHIFT.inv())
        }
        return if (mods == 0) KeyStep.Text(rest) else null
    }

    private class Token(val text: String, val quoted: Boolean)

    private fun tokenize(notation: String): List<Token>? {
        val tokens = mutableListOf<Token>()
        val current = StringBuilder()
        var inToken = false
        var quoted = false
        var inQuotes = false
        var i = 0
        while (i < notation.length) {
            val c = notation[i]
            when {
                c == '\\' && i + 1 < notation.length -> {
                    current.append(notation[i + 1])
                    inToken = true
                    i++
                }
                c == '"' -> {
                    inQuotes = !inQuotes
                    quoted = true
                    inToken = true
                }
                c.isWhitespace() && !inQuotes -> {
                    if (inToken) tokens += Token(current.toString(), quoted)
                    current.setLength(0)
                    inToken = false
                    quoted = false
                }
                else -> {
                    current.append(c)
                    inToken = true
                }
            }
            i++
        }
        if (inQuotes) return null
        if (inToken) tokens += Token(current.toString(), quoted)
        return tokens
    }
}

/**
 * Sends [steps] with exactly their own modifiers. Latched Ctrl and Alt are dropped first, so a
 * shortcut such as the tmux prefix is never changed by a modifier the user latched earlier.
 */
fun TerminalSession.sendSteps(steps: List<KeyStep>) {
    ctrlLatched = false
    altLatched = false
    for (step in steps) {
        when (step) {
            is KeyStep.Key -> sendKey(step.key, step.mods, applyLatched = false)
            is KeyStep.Text -> typeText(step.text, step.mods, applyLatched = false)
        }
    }
}
