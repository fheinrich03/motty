package dev.motty.terminal

/** Keys understood by [GhosttyTerminal.encodeKey]. Keep in sync with the MOTTY_KEY_* enum in motty_jni.c. */
object TerminalKey {
    const val ENTER = 1
    const val TAB = 2
    const val ESCAPE = 3
    const val BACKSPACE = 4
    const val DELETE = 5
    const val UP = 6
    const val DOWN = 7
    const val LEFT = 8
    const val RIGHT = 9
    const val HOME = 10
    const val END = 11
    const val PAGE_UP = 12
    const val PAGE_DOWN = 13
    const val INSERT = 14
    const val SPACE = 15
    private const val F1 = 20
    private const val A = 40
    private const val DIGIT_0 = 70

    /** F1 to F12. */
    fun function(n: Int): Int {
        require(n in 1..12) { "F$n" }
        return F1 + n - 1
    }

    /** The key for an ASCII letter or digit, or null for any other character. */
    fun forChar(c: Char): Int? = when (c.lowercaseChar()) {
        in 'a'..'z' -> A + (c.lowercaseChar() - 'a')
        in '0'..'9' -> DIGIT_0 + (c - '0')
        ' ' -> SPACE
        else -> null
    }
}

/** Modifier bits, the same values as GHOSTTY_MODS_* in libghostty-vt. */
object TerminalMods {
    const val SHIFT = 1 shl 0
    const val CTRL = 1 shl 1
    const val ALT = 1 shl 2
}
