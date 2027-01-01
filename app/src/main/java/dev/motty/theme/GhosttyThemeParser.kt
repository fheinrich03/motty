package dev.motty.theme

/**
 * Reads a theme in Ghostty's format, the one the iTerm2-Color-Schemes `ghostty/` folder uses:
 *
 * ```
 * palette = 0=#45475a
 * background = #1e1e2e
 * foreground = #cdd6f4
 * cursor-color = #f5e0dc
 * selection-background = #f5e0dc
 * ```
 *
 * A theme needs a background, a foreground and all 16 palette entries; anything else is optional
 * and gets a value from [ThemeMapper.terminal]. Colours are `#rrggbb` or `#rgb`, the `#` is
 * optional; other settings and the palette entries from 16 on are ignored.
 */
object GhosttyThemeParser {
    /** A real theme is about 500 bytes; anything much bigger is not one. */
    const val MAX_CHARS = 16 * 1024

    /** The colours in [text], or null if it is too big or misses something a theme needs. */
    fun parse(text: String): TerminalColors? {
        if (text.length > MAX_CHARS) return null
        val ansi = arrayOfNulls<Int>(TerminalColors.ANSI_COUNT)
        val settings = HashMap<String, Int>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val separator = line.indexOf('=')
            if (separator < 0) continue
            val key = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim()
            if (key == "palette") {
                val entrySeparator = value.indexOf('=')
                if (entrySeparator < 0) continue
                val index = value.substring(0, entrySeparator).trim().toIntOrNull() ?: continue
                val color = parseColor(value.substring(entrySeparator + 1)) ?: continue
                if (index in ansi.indices) ansi[index] = color
            } else {
                parseColor(value)?.let { settings[key] = it }
            }
        }
        val background = settings["background"] ?: return null
        val foreground = settings["foreground"] ?: return null
        if (ansi.any { it == null }) return null
        return ThemeMapper.terminal(
            background = background,
            foreground = foreground,
            ansi = ansi.map { it!! },
            cursor = settings["cursor-color"],
            cursorText = settings["cursor-text"],
            selectionBackground = settings["selection-background"],
            selectionForeground = settings["selection-foreground"],
        )
    }

    /** `#rrggbb`, `rrggbb`, `#rgb` or `rgb`; null for anything else, such as a colour name. */
    fun parseColor(text: String): Int? {
        val digits = text.trim().removePrefix("#")
        if (digits.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
        return when (digits.length) {
            6 -> digits.toInt(16)
            3 -> Colors.rgb(
                digits[0].digitToInt(16) * 17,
                digits[1].digitToInt(16) * 17,
                digits[2].digitToInt(16) * 17,
            )
            else -> null
        }
    }
}
