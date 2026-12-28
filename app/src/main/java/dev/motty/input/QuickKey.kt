package dev.motty.input

import dev.motty.terminal.TerminalSession

/**
 * A single key for the toolbar or a volume key. Ctrl and Alt have no [keys]: they latch for the
 * next key instead. [repeats] keys repeat while held.
 */
enum class QuickKey(val label: String, val title: String, val keys: String?, val repeats: Boolean = false) {
    ESC("Esc", "Escape", "Esc"),
    CTRL("Ctrl", "Ctrl (latches)", null),
    ALT("Alt", "Alt (latches)", null),
    TAB("Tab", "Tab", "Tab"),
    SHIFT_TAB("⇧Tab", "Shift+Tab", "S-Tab"),
    PREFIX("Pfx", "tmux prefix", "Prefix"),
    ENTER("⏎", "Enter", "Enter"),
    CTRL_C("^C", "Ctrl+C", "C-c"),
    LEFT("←", "Arrow left", "Left", repeats = true),
    DOWN("↓", "Arrow down", "Down", repeats = true),
    UP("↑", "Arrow up", "Up", repeats = true),
    RIGHT("→", "Arrow right", "Right", repeats = true),
    HOME("Home", "Home", "Home"),
    END("End", "End", "End"),
    PAGE_UP("PgUp", "Page up", "PgUp", repeats = true),
    PAGE_DOWN("PgDn", "Page down", "PgDn", repeats = true),
    BACKSPACE("⌫", "Backspace", "BSpace", repeats = true),
    PIPE("|", "|", "|"),
    TILDE("~", "~", "~"),
    SLASH("/", "/", "/"),
    DASH("-", "-", "-"),
    UNDERSCORE("_", "_", "_"),
    ;

    /** Ctrl or Alt: shown highlighted while latched. */
    fun isLatched(session: TerminalSession): Boolean = when (this) {
        CTRL -> session.ctrlLatched
        ALT -> session.altLatched
        else -> false
    }

    /** Presses the key on [session]: sends it, or toggles the Ctrl or Alt latch. */
    fun press(session: TerminalSession, prefix: List<KeyStep>) {
        when (this) {
            CTRL -> session.ctrlLatched = !session.ctrlLatched
            ALT -> session.altLatched = !session.altLatched
            else -> keys?.let { KeyNotation.parse(it, prefix) }?.let { steps -> pressSteps(session, steps) }
        }
    }

    // A single key keeps the latched modifiers, so latched Ctrl then ← sends Ctrl+←.
    private fun pressSteps(session: TerminalSession, steps: List<KeyStep>) {
        val step = steps.singleOrNull()
        when {
            this == PREFIX -> session.sendSteps(steps)
            step is KeyStep.Key -> session.sendKey(step.key, step.mods)
            step is KeyStep.Text -> session.typeText(step.text, step.mods)
            else -> session.sendSteps(steps)
        }
    }

    companion object {
        /** Keys offered for the volume buttons: no symbols, which the soft keyboard has. */
        val forVolume = listOf(CTRL, ALT, ESC, TAB, SHIFT_TAB, ENTER, PREFIX, UP, DOWN, LEFT, RIGHT, PAGE_UP, PAGE_DOWN)

        /** Hidden from the toolbar until enabled in the settings. */
        val hiddenByDefault = setOf(SHIFT_TAB, PREFIX, ENTER, CTRL_C, BACKSPACE)
    }
}
