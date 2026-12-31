package dev.motty.herdr

import dev.motty.session.SessionTarget
import dev.motty.tmux.TmuxCommands

/** Commands typed into the remote shell to enter herdr (checked against herdr 0.9.5). */
object HerdrCommands {
    /** herdr's own rule (`session::validate_name`): ASCII letters, digits, '.', '_' and '-', at most 64 bytes. */
    private val sessionName = Regex("[A-Za-z0-9._-]{1,64}")

    /** Public workspace, tab and pane ids look like `w1`, `wJ`, `w1:t2` or `w1:p3`. */
    private val objectId = Regex("[A-Za-z0-9:_-]{1,64}")
    private val invalidNameChars = Regex("[^A-Za-z0-9._-]+")

    fun isValidSession(name: String): Boolean = sessionName.matches(name) && name != "." && name != ".."

    fun isValidId(id: String): Boolean = objectId.matches(id)

    /** Turns what the user typed into a name herdr accepts. */
    fun newSessionName(input: String): String = input.trim().replace(invalidNameChars, "-").take(64)

    /**
     * Attaches to [target], starting its server if it is not running. `herdr session attach
     * default` means the default session. A workspace, tab or agent pane in [target] is focused
     * first through herdr's socket API, which moves every client attached to that session, so the
     * new client opens there too. Focus errors are dropped: a closed workspace must not keep the
     * attach from running. Like tmux, typed into the interactive shell with a leading space and
     * `exec`, so detaching ends the connection.
     */
    fun attach(herdrPath: String, target: SessionTarget.Herdr): String {
        val herdr = TmuxCommands.quote(herdrPath)
        val session = TmuxCommands.quote(target.name)
        val focus = listOfNotNull(
            target.workspace?.let { "workspace focus ${TmuxCommands.quote(it)}" },
            target.tab?.let { "tab focus ${TmuxCommands.quote(it)}" },
            // herdr's CLI focuses panes only by direction; `agent focus` takes the pane id of an agent.
            target.pane?.let { "agent focus ${TmuxCommands.quote(it)}" },
        ).joinToString("") { "$herdr --session $session $it >/dev/null 2>&1; " }
        return " ${focus}exec $herdr session attach $session\r"
    }
}
