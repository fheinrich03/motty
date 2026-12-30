package dev.motty.features.usage

import dev.motty.features.agents.AgentKind

/** One rate-limit window of an account, e.g. the 5-hour or the weekly limit. */
data class UsageWindow(
    val label: String,
    val percent: Int,
    val resetsIn: String,
    /** Where usage should be by now to last the window, in percent; null if unknown. */
    val pace: Int?,
)

data class UsageAccount(
    val kind: AgentKind,
    val plan: String,
    val host: String,
    val updated: String,
    val windows: List<UsageWindow>,
)

data class CostDay(val day: String, val dollarsByModel: Map<String, Double>)

data class ServerStats(
    val host: String,
    val kernel: String,
    val uptime: String,
    val load: String,
    val cpuPerCore: List<Int>,
    val memoryUsedGb: Double,
    val memoryTotalGb: Double,
    val swapUsedGb: Double,
    val disks: List<Pair<String, Int>>,
    val topPrograms: List<Pair<String, Int>>,
)

/** Account limits, spend and host load, as motty-host will collect them. */
interface UsageSource {
    val accounts: List<UsageAccount>

    fun cost(days: Int): List<CostDay>

    val servers: List<ServerStats>
}

class FakeUsageSource : UsageSource {
    override val accounts = listOf(
        UsageAccount(
            AgentKind.CLAUDE, "Max", "devbox", "1m",
            listOf(UsageWindow("5h", 68, "1h 40m", pace = 55), UsageWindow("7d", 31, "3d 6h", pace = 52), UsageWindow("Opus", 12, "3d 6h", pace = null)),
        ),
        UsageAccount(
            AgentKind.CODEX, "Plus", "mini", "3m",
            listOf(UsageWindow("5h", 22, "3h 10m", pace = 35), UsageWindow("7d", 47, "5d 2h", pace = 28)),
        ),
    )

    override fun cost(days: Int): List<CostDay> = (days - 1 downTo 0).map { back ->
        val seed = (back * 37 + 11) % 23
        CostDay(
            day = if (back == 0) "today" else "-${back}d",
            dollarsByModel = mapOf("opus" to 2.0 + seed * 0.4, "sonnet" to 1.0 + (seed % 7) * 0.3, "gpt-5" to (seed % 5) * 0.5),
        )
    }

    override val servers = listOf(
        ServerStats(
            "devbox", "Linux 6.12", "12d 4h", "1.42 0.98 0.77",
            cpuPerCore = listOf(34, 12, 71, 8, 22, 5, 46, 18),
            memoryUsedGb = 11.3, memoryTotalGb = 32.0, swapUsedGb = 0.2,
            disks = listOf("/" to 61, "/home" to 38),
            topPrograms = listOf("java (gradle)" to 38, "node" to 14, "claude" to 6, "tmux" to 1),
        ),
        ServerStats(
            "mini", "Darwin 25.1", "3d 20h", "2.10 1.75 1.60",
            cpuPerCore = listOf(18, 25, 9, 14, 40, 3, 2, 1, 11, 6),
            memoryUsedGb = 12.8, memoryTotalGb = 16.0, swapUsedGb = 1.1,
            disks = listOf("/" to 72),
            topPrograms = listOf("node (vite)" to 21, "codex" to 9, "herdr" to 2),
        ),
    )
}
