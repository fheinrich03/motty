package dev.motty.theme

/**
 * The colours of the terminal, as opaque `0xRRGGBB` ints (the alpha byte is ignored).
 * [cursor], [cursorText], [selectionBackground] and [selectionForeground] are never unset here:
 * a theme file that leaves them out gets them from [ThemeMapper.fillTerminal].
 */
class TerminalColors(
    val background: Int,
    val foreground: Int,
    val cursor: Int,
    /** The glyph under a block cursor. */
    val cursorText: Int,
    val selectionBackground: Int,
    val selectionForeground: Int,
    /** The 16 ANSI colours: 0-7 normal, 8-15 bright. */
    val ansi: List<Int>,
) {
    init {
        require(ansi.size == ANSI_COUNT) { "a theme needs $ANSI_COUNT ANSI colours, got ${ansi.size}" }
    }

    /**
     * The whole 256-colour palette: [ansi] first, then the xterm 6x6x6 colour cube and the grey
     * ramp, as Ghostty builds them.
     */
    val palette: IntArray by lazy {
        IntArray(PALETTE_SIZE) { index ->
            when {
                index < ANSI_COUNT -> ansi[index]
                index < CUBE_END -> {
                    val cube = index - ANSI_COUNT
                    cubeLevel(cube / 36) shl 16 or (cubeLevel(cube / 6 % 6) shl 8) or cubeLevel(cube % 6)
                }
                else -> {
                    val grey = 8 + (index - CUBE_END) * 10
                    grey shl 16 or (grey shl 8) or grey
                }
            }
        }
    }

    private fun cubeLevel(step: Int) = if (step == 0) 0 else step * 40 + 55

    companion object {
        const val ANSI_COUNT = 16
        const val PALETTE_SIZE = 256
        private const val CUBE_END = 232
    }
}

/** The colours of motty's own screens, as opaque `0xRRGGBB` ints. */
class UiColors(
    /** Screens, and what the terminal previews sit on. */
    val background: Int,
    /** Cards and grouped rows. */
    val card: Int,
    /** Sheets, popover menus and dialogs, one step above the cards. */
    val raised: Int,
    /** Pressed rows, text fields and the selected option of a segment pill. */
    val high: Int,
    val separator: Int,
    val text: Int,
    val textSecondary: Int,
    val textTertiary: Int,
    val accent: Int,
    val onAccent: Int,
    /** Accent tint behind selected rows and small "in use" badges. */
    val accentContainer: Int,
    val destructive: Int,
    val destructiveContainer: Int,
    /** An agent that waits for you, or a host that needs attention. */
    val attention: Int,
    /** Finished, or a connection that is up. */
    val ok: Int,
    val idle: Int,
    /** Behind the terminal and its previews. */
    val terminalBackdrop: Int,
)

/**
 * One complete theme: every colour the app draws comes from here, the terminal's 16 ANSI colours,
 * background, foreground, cursor and selection as well as the surfaces and accents of the UI.
 */
class ThemeTokens(
    /** Stable key: what is stored as the choice and the name of the cache file. */
    val id: String,
    val name: String,
    val terminal: TerminalColors,
    val ui: UiColors,
) {
    /** True for a light theme: it picks Material's light scheme and dark system bar icons. */
    val isLight: Boolean get() = Colors.luminance(ui.background) > LIGHT_LUMINANCE

    private companion object {
        const val LIGHT_LUMINANCE = 0.3
    }
}
