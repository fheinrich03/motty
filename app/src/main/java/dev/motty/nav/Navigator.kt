package dev.motty.nav

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Bottom sheets that more than one screen opens. */
sealed interface Sheet {
    /** Usage, cost and server stats of the agents' accounts. */
    data object Usage : Sheet

    /** Dev servers found on the hosts, to open in the web preview. */
    data object WebServers : Sheet

    /** Simulators and Mac apps on the hosts (Home's phone icon). */
    data object Devices : Sheet

    /** Web servers, simulators and Mac apps in one sheet (the terminal's compass). */
    data object Preview : Sheet

    /** Pair with a QR code or add a host by hand. */
    data object NewHost : Sheet

    /** An agent's details: last reply, ids and a reply box. */
    data class AgentDetail(val agentId: String) : Sheet

    /** Pick an agent to start in a workspace. */
    data class NewAgent(val workspace: String) : Sheet

    /** Start a Chief: host, agent and where it runs. */
    data object ChiefSetup : Sheet

    /** Every saved terminal command, to send one again. */
    data object History : Sheet
}

/** The app's back stack: the last route is on screen, Back pops it, Home is always at the bottom. */
class Navigator {
    val stack = mutableStateListOf<Route>(Route.Home)
    var sheet by mutableStateOf<Sheet?>(null)

    /** Whether the jump dialog, the tree of every machine, session and tab with one search, covers the app. */
    var jumpOpen by mutableStateOf(false)

    val current: Route get() = stack.last()
    val canPop: Boolean get() = stack.size > 1

    fun push(route: Route) {
        sheet = null
        jumpOpen = false
        if (current != route) stack.add(route)
    }

    fun pop(): Boolean {
        if (!canPop) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    /** Pops everything above [route] if it is on the stack, else pushes it. */
    fun bringToFront(route: Route) {
        sheet = null
        jumpOpen = false
        val index = stack.lastIndexOf(route)
        if (index < 0) {
            stack.add(route)
            return
        }
        while (stack.lastIndex > index) stack.removeAt(stack.lastIndex)
    }

    /** Back to Home with nothing above it. */
    fun home() {
        sheet = null
        jumpOpen = false
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Removes [route] wherever it is on the stack (not Home). */
    fun remove(route: Route) {
        if (route == Route.Home) return
        stack.removeAll { it == route }
    }
}
