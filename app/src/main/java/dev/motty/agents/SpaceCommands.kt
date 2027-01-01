package dev.motty.agents

import dev.motty.push.HostHelper
import dev.motty.session.SessionTarget
import net.schmizz.sshj.SSHClient
import org.json.JSONObject
import java.io.IOException

/** What the Spaces and sidebar menus act on: a tmux or herdr session, or a part of one. */
sealed interface SpaceItem {
    /** The session it belongs to, as the terminal would attach it. */
    val session: SessionTarget

    data class TmuxSession(val name: String) : SpaceItem {
        override val session get() = SessionTarget.Tmux(name)
    }

    /** A tmux pane by its id, like `%3`. */
    data class TmuxPane(val sessionName: String, val pane: String) : SpaceItem {
        override val session get() = SessionTarget.Tmux(sessionName)
    }

    data class HerdrSession(val name: String) : SpaceItem {
        override val session get() = SessionTarget.Herdr(name)
    }

    data class HerdrWorkspace(val sessionName: String, val id: String) : SpaceItem {
        override val session get() = SessionTarget.Herdr(sessionName)
    }

    data class HerdrTab(val sessionName: String, val id: String) : SpaceItem {
        override val session get() = SessionTarget.Herdr(sessionName)
    }

    data class HerdrPane(val sessionName: String, val id: String) : SpaceItem {
        override val session get() = SessionTarget.Herdr(sessionName)
    }
}

/** A menu action, run by motty-host on the item's host (host/README.md, "the Spaces menu"). */
sealed interface SpaceCommand {
    val item: SpaceItem

    /** Closes a workspace, tab or pane; for a whole session see [Kill]. */
    data class Close(override val item: SpaceItem) : SpaceCommand

    /** Ends a whole tmux session, or stops a herdr session. */
    data class Kill(override val item: SpaceItem) : SpaceCommand

    data class Rename(override val item: SpaceItem, val name: String) : SpaceCommand

    /** A window in a tmux session, a workspace in a herdr session, a tab in a herdr workspace. */
    data class New(override val item: SpaceItem) : SpaceCommand
}

/** A host whose motty-host predates the Spaces menu. */
class HelperTooOldException :
    IOException("This host's motty-host is too old for this menu. Update it there: motty-host update --unstable")

object SpaceCommands {
    /** The motty-host arguments for [command]. */
    fun args(command: SpaceCommand): List<String> = when (command) {
        is SpaceCommand.Close -> listOf("close", "--json") + when (val item = command.item) {
            is SpaceItem.TmuxPane -> listOf("--pane", item.pane)
            is SpaceItem.HerdrWorkspace -> listOf("--herdr", item.sessionName, "--workspace", item.id)
            is SpaceItem.HerdrTab -> listOf("--herdr", item.sessionName, "--tab", item.id)
            is SpaceItem.HerdrPane -> listOf("--herdr", item.sessionName, "--pane", item.id)
            is SpaceItem.TmuxSession, is SpaceItem.HerdrSession -> error("a session is killed, not closed")
        }
        is SpaceCommand.Kill -> listOf("kill", "--json") + when (val item = command.item) {
            is SpaceItem.TmuxSession -> listOf("--tmux-session", item.name)
            is SpaceItem.HerdrSession -> listOf("--herdr", item.name)
            else -> error("only a session is killed")
        }
        is SpaceCommand.Rename -> listOf("rename", "--json", "--name", command.name) + when (val item = command.item) {
            is SpaceItem.TmuxSession -> listOf("--tmux-session", item.name)
            is SpaceItem.HerdrWorkspace -> listOf("--herdr", item.sessionName, "--workspace", item.id)
            is SpaceItem.HerdrTab -> listOf("--herdr", item.sessionName, "--tab", item.id)
            is SpaceItem.HerdrPane -> listOf("--herdr", item.sessionName, "--pane", item.id)
            is SpaceItem.TmuxPane, is SpaceItem.HerdrSession -> error("no rename for ${command.item}")
        }
        is SpaceCommand.New -> listOf("new", "--json") + when (val item = command.item) {
            is SpaceItem.TmuxSession -> listOf("--tmux-session", item.name)
            is SpaceItem.HerdrSession -> listOf("--herdr", item.name)
            is SpaceItem.HerdrWorkspace -> listOf("--herdr", item.sessionName, "--workspace", item.id)
            else -> error("nothing new in ${command.item}")
        }
    }

    /**
     * Runs [command] and returns where to open what it created (for [SpaceCommand.New]), else
     * null. Throws with motty-host's reason, or [HelperTooOldException] for an old helper.
     */
    fun run(client: SSHClient, helperPath: String?, command: SpaceCommand): SessionTarget? {
        val output = try {
            HostHelper.run(client, helperPath, args(command))
        } catch (e: IOException) {
            if (e.message.orEmpty().contains("unknown command")) throw HelperTooOldException()
            throw e
        }
        val report = JSONObject(output)
        if (!report.optBoolean("ok")) throw RefusedException(report.optString("error").ifEmpty { "motty-host refused" })
        if (command !is SpaceCommand.New) return null
        return when (val session = command.item.session) {
            is SessionTarget.Tmux -> session
            is SessionTarget.Herdr -> SessionTarget.Herdr(session.name, tab = report.optString("tab").ifEmpty { null })
        }
    }
}
