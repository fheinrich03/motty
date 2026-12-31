package dev.motty.session

import dev.motty.herdr.HerdrCommands
import dev.motty.tmux.TmuxCommands

/** The multiplexer session a terminal attaches to after login. */
sealed interface SessionTarget {
    /** The session name on the host. */
    val name: String

    /** The multiplexer's command name, shown next to the session name. */
    val multiplexer: String

    /** Whether every part can be typed into a shell safely. */
    val isValid: Boolean

    /** For headers and notifications, such as "tmux · work". */
    val label: String get() = "$multiplexer · $name"

    data class Tmux(override val name: String) : SessionTarget {
        override val multiplexer get() = "tmux"
        override val isValid get() = TmuxCommands.isValidName(name)
    }

    /**
     * A herdr session, optionally with the workspace, tab or agent pane to focus before attaching.
     * Ids are herdr's public handles such as `w1`, `w1:t2` and `w1:p3`.
     */
    data class Herdr(
        override val name: String,
        val workspace: String? = null,
        val tab: String? = null,
        val pane: String? = null,
    ) : SessionTarget {
        override val multiplexer get() = "herdr"
        override val isValid
            get() = HerdrCommands.isValidSession(name) && listOfNotNull(workspace, tab, pane).all(HerdrCommands::isValidId)

        /** The session alone: re-attaching keeps whatever the user focused in herdr since. */
        fun withoutFocus() = Herdr(name)
    }
}
