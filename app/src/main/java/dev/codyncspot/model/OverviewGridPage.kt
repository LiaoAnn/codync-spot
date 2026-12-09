package dev.codyncspot.model

/** Each slot carries its own host, including same-host group lookup and last-seen information. */
data class OverviewBotItem(
    val bot: BotSummary,
    val host: HostSnapshot,
) {
    val key: BotKey get() = bot.key
    val isFresh: Boolean get() = host.link == HostLink.Connected && host.rosterReady
}

/** Slots are always top-left, top-right, bottom-left, bottom-right; empty slots have no interaction. */
data class OverviewGridPage(
    val scope: HostFilter,
    val slots: List<OverviewBotItem?>,
) {
    init {
        require(slots.size == SLOT_COUNT) { "An overview page has exactly four slots" }
    }

    companion object {
        const val SLOT_COUNT = 4
    }
}

/** Includes hosts with no bots or no roster; connection and readiness are independent signals. */
data class HostHealthSummary(
    val hosts: List<HostSnapshot>,
) {
    val offline: Int get() = hosts.count { it.link == HostLink.Offline }
    val needsPairing: Int get() = hosts.count { it.link is HostLink.NeedsPairing }
    val updateNeeded: Int get() = hosts.count { it.link is HostLink.UpdateNeeded }
    val loading: Int
        get() = hosts.count {
            it.link == HostLink.Connecting || (it.link == HostLink.Connected && !it.rosterReady)
        }
    val healthy: Int get() = hosts.count { it.link == HostLink.Connected && it.rosterReady }
}

/** Atomic rendering snapshot: the same ordering drives overview pages and single-bot traversal. */
data class OverviewProjection(
    val scope: HostFilter,
    val bots: List<OverviewBotItem>,
    val pages: List<OverviewGridPage>,
    val health: HostHealthSummary,
)
