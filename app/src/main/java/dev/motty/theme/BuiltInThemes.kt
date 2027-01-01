package dev.motty.theme

/** The two themes that ship with motty; every other theme is downloaded from the library. */
object BuiltInThemes {
    const val DARK_ID = "motty-dark"
    const val LIGHT_ID = "motty-light"

    /** motty's own look: near-black surfaces and one neon-green accent, with Tomorrow Night's ANSI colours. */
    val dark = ThemeTokens(
        id = DARK_ID,
        name = "motty Dark",
        terminal = TerminalColors(
            background = 0x1B1C1E,
            foreground = 0xC5C8C6,
            cursor = 0xC5C8C6,
            cursorText = 0x1B1C1E,
            selectionBackground = 0x373B41,
            selectionForeground = 0xC5C8C6,
            ansi = listOf(
                0x1D1F21, 0xCC6666, 0xB5BD68, 0xF0C674, 0x81A2BE, 0xB294BB, 0x8ABEB7, 0xC5C8C6,
                0x666666, 0xD54E53, 0xB9CA4A, 0xE7C547, 0x7AA6DA, 0xC397D8, 0x70C0B1, 0xEAEAEA,
            ),
        ),
        ui = UiColors(
            background = 0x010102,
            card = 0x121416,
            raised = 0x1C1E21,
            high = 0x26292D,
            separator = 0x24272B,
            text = 0xF2F3F5,
            textSecondary = 0x8C9196,
            textTertiary = 0x5E6369,
            accent = 0x00FF00,
            onAccent = 0x000000,
            accentContainer = 0x0F3A16,
            destructive = 0xFF4D4F,
            destructiveContainer = 0x3A1416,
            attention = 0xF5A623,
            ok = 0x34D058,
            idle = 0x6B7076,
            terminalBackdrop = 0x1B1C1E,
        ),
    )

    /** A light counterpart: GitHub Light's ANSI colours on white, with a green accent. */
    val light = ThemeMapper.tokens(
        id = LIGHT_ID,
        name = "motty Light",
        terminal = ThemeMapper.terminal(
            background = 0xFAFAFC,
            foreground = 0x1F2328,
            ansi = listOf(
                0x24292F, 0xCF222E, 0x116329, 0x4D2D00, 0x0969DA, 0x8250DF, 0x1B7C83, 0x6E7781,
                0x57606A, 0xA40E26, 0x1A7F37, 0x633C01, 0x218BFF, 0xA475F9, 0x3192AA, 0x8C959F,
            ),
            cursor = 0x1F2328,
            selectionBackground = 0xB6D6FB,
            selectionForeground = 0x1F2328,
        ),
        accent = 0x1A7F37,
    )

    val all = listOf(dark, light)

    fun byId(id: String): ThemeTokens? = all.firstOrNull { it.id == id }
}
