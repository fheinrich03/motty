package dev.motty.theme

/**
 * Turns the terminal colours of a theme file into the full token set. Terminal themes only know
 * the terminal, so the UI is derived from them: surfaces blend the background towards the
 * foreground, the accent and the status colours are ANSI colours.
 */
object ThemeMapper {
    fun terminal(
        background: Int,
        foreground: Int,
        ansi: List<Int>,
        cursor: Int? = null,
        cursorText: Int? = null,
        selectionBackground: Int? = null,
        selectionForeground: Int? = null,
    ) = TerminalColors(
        background = background,
        foreground = foreground,
        cursor = cursor ?: foreground,
        cursorText = cursorText ?: background,
        selectionBackground = selectionBackground ?: Colors.blend(background, foreground, SELECTION_MIX),
        selectionForeground = selectionForeground ?: foreground,
        ansi = ansi,
    )

    /** The UI colours for [terminal]; [accent] overrides the ANSI blue that is used otherwise. */
    fun ui(terminal: TerminalColors, accent: Int? = null): UiColors {
        val background = terminal.background
        val foreground = terminal.foreground
        val ansi = terminal.ansi
        fun surface(amount: Float) = Colors.blend(background, foreground, amount)

        val accentColor = accent ?: readable(background, listOf(ansi[4], ansi[12], ansi[2], ansi[10], ansi[5], ansi[13]), foreground)
        val destructive = readable(background, listOf(ansi[1], ansi[9]), ansi[1])
        val textTertiary = Colors.blend(foreground, background, 0.62f)
        return UiColors(
            background = background,
            card = surface(0.05f),
            raised = surface(0.09f),
            high = surface(0.14f),
            separator = surface(0.12f),
            text = foreground,
            textSecondary = Colors.blend(foreground, background, 0.42f),
            textTertiary = textTertiary,
            accent = accentColor,
            onAccent = Colors.onColor(accentColor),
            accentContainer = Colors.blend(background, accentColor, 0.22f),
            destructive = destructive,
            destructiveContainer = Colors.blend(background, destructive, 0.22f),
            attention = readable(background, listOf(ansi[3], ansi[11]), ansi[3]),
            ok = readable(background, listOf(ansi[2], ansi[10]), ansi[2]),
            idle = textTertiary,
            terminalBackdrop = background,
        )
    }

    fun tokens(id: String, name: String, terminal: TerminalColors, accent: Int? = null) =
        ThemeTokens(id, name, terminal, ui(terminal, accent))

    /** The first of [candidates] that stands out from [background], else [fallback]. */
    private fun readable(background: Int, candidates: List<Int>, fallback: Int): Int =
        candidates.firstOrNull { Colors.contrast(it, background) >= MIN_CONTRAST } ?: fallback

    private const val MIN_CONTRAST = 3.0
    private const val SELECTION_MIX = 0.25f
}
