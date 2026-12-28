package dev.motty.input

/** A named key sequence in [KeyNotation], such as `Prefix c` for a new tmux window. */
data class Shortcut(val label: String, val keys: String)

data class ShortcutGroup(val id: String, val title: String, val shortcuts: List<Shortcut>)

/**
 * The built-in groups of the shortcut panel. Agent keys follow each tool's defaults as of December
 * 2026: Claude Code interactive mode docs, the Codex CLI docs and TUI source (Esc interrupts a turn),
 * OpenCode keybinds docs. Approval keys are not documented alike, so the groups offer Enter and Esc.
 */
object Shortcuts {
    const val CUSTOM_GROUP = "custom"

    val tmux = ShortcutGroup(
        "tmux", "tmux",
        listOf(
            Shortcut("New window", "Prefix c"),
            Shortcut("Prev", "Prefix p"),
            Shortcut("Next", "Prefix n"),
            Shortcut("Last", "Prefix l"),
            Shortcut("Windows", "Prefix w"),
            Shortcut("Split │", "Prefix %"),
            Shortcut("Split ─", "Prefix \\\""),
            Shortcut("Next pane", "Prefix o"),
            Shortcut("Zoom", "Prefix z"),
            Shortcut("Scroll ↑", "Prefix [ PgUp"),
            Shortcut("Page ↓", "PgDn"),
            Shortcut("Copy mode", "Prefix ["),
            Shortcut("Exit copy", "q"),
            Shortcut("Paste", "Prefix ]"),
            Shortcut("Rename", "Prefix ,"),
            Shortcut("Sessions", "Prefix s"),
            Shortcut("Detach", "Prefix d"),
            Shortcut("Kill pane", "Prefix x"),
            Shortcut("Prefix", "Prefix"),
        ),
    )

    val claude = ShortcutGroup(
        "claude", "Claude",
        listOf(
            Shortcut("Interrupt", "Esc"),
            Shortcut("Mode", "S-Tab"),
            Shortcut("Enter", "Enter"),
            Shortcut("Esc Esc", "Esc Esc"),
            Shortcut("/", "/"),
            Shortcut("!", "!"),
            Shortcut("@", "@"),
            Shortcut("History", "C-r"),
            Shortcut("Transcript", "C-o"),
            Shortcut("Tasks", "C-t"),
            Shortcut("Model", "M-p"),
            Shortcut("Thinking", "M-t"),
            Shortcut("Redraw", "C-l"),
            Shortcut("Ctrl+C", "C-c"),
        ),
    )

    val codex = ShortcutGroup(
        "codex", "Codex",
        listOf(
            Shortcut("Interrupt", "Esc"),
            Shortcut("Enter", "Enter"),
            Shortcut("Edit prev", "Esc Esc"),
            Shortcut("Queue", "Tab"),
            Shortcut("/", "/"),
            Shortcut("!", "!"),
            Shortcut("@", "@"),
            Shortcut("History", "C-r"),
            Shortcut("Copy reply", "C-o"),
            Shortcut("Clear", "C-l"),
            Shortcut("Ctrl+C", "C-c"),
        ),
    )

    val opencode = ShortcutGroup(
        "opencode", "OpenCode",
        listOf(
            Shortcut("Interrupt", "Esc"),
            Shortcut("Agent", "S-Tab"),
            Shortcut("Enter", "Enter"),
            Shortcut("Commands", "C-p"),
            Shortcut("/", "/"),
            Shortcut("!", "!"),
            Shortcut("@", "@"),
            Shortcut("New session", "C-x n"),
            Shortcut("Sessions", "C-x l"),
            Shortcut("Models", "C-x m"),
            Shortcut("Undo", "C-x u"),
            Shortcut("Redo", "C-x r"),
            Shortcut("Compact", "C-x c"),
            Shortcut("Editor", "C-x e"),
            Shortcut("Ctrl+C", "C-c"),
        ),
    )

    val builtIn = listOf(tmux, claude, codex, opencode)

    /** The panel's groups: the built-in ones and the user's own shortcuts. */
    fun groups(custom: List<Shortcut>) = builtIn + ShortcutGroup(CUSTOM_GROUP, "Mine", custom)
}
