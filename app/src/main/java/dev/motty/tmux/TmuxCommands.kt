package dev.motty.tmux

/** Commands typed into the remote shell to enter tmux. */
object TmuxCommands {
    /**
     * Attaches to [session], creating it if needed. Typed into the interactive shell, so it works
     * the same over SSH and Mosh. The leading space keeps it out of bash and zsh history; `exec`
     * makes detaching end the connection instead of dropping back to a bare shell. `-u` forces
     * UTF-8 even when the host's locale is not set for SSH.
     */
    fun attach(tmuxPath: String, session: String): String =
        " exec ${quote(tmuxPath)} -u new -A -s ${quote(session)}\r"

    /**
     * Quotes [value] as one word for sh, bash, zsh and fish. Fish treats `\'` and `\\` as escapes
     * even inside single quotes, so both characters are put outside the quotes, escaped.
     */
    fun quote(value: String): String = buildString {
        append('\'')
        for (c in value) {
            when (c) {
                '\'' -> append("'\\''")
                '\\' -> append("'\\\\'")
                else -> append(c)
            }
        }
        append('\'')
    }

    /** A session name is typed into a shell, so it must be one line of printable text. */
    fun isValidName(name: String): Boolean = name.isNotBlank() && name.none { it.isISOControl() }

    /** tmux does not allow '.' and ':' in session names; spaces are legal but awkward to type. */
    fun newSessionName(input: String): String = input.trim().replace(Regex("[.:\\s]+"), "-")
}
