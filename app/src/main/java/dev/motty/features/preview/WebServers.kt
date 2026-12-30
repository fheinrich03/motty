package dev.motty.features.preview

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A dev server listening on a host, found by motty-host. */
data class WebServer(
    val id: String,
    val host: String,
    val title: String,
    val process: String,
    val pid: Int,
    val port: Int,
    /** Started from the session that is open now. */
    val current: Boolean,
)

/** Dev servers on the hosts, for the web preview. */
interface WebServerSource {
    val servers: List<WebServer>

    fun server(id: String): WebServer? = servers.firstOrNull { it.id == id }

    fun stop(id: String)
}

class FakeWebServerSource : WebServerSource {
    private var list by mutableStateOf(
        listOf(
            WebServer("vite", "mini", "kanzlei · invoices", "vite", 48211, 5173, current = true),
            WebServer("storybook", "mini", "Storybook", "storybook", 48230, 6006, current = false),
            WebServer("docs", "devbox", "motty docs", "python -m http.server", 9120, 8000, current = false),
        ),
    )
    override val servers: List<WebServer> get() = list

    override fun stop(id: String) {
        list = list.filterNot { it.id == id }
    }
}
