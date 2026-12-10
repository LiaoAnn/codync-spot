package dev.codyncspot.model

/**
 * Everything the screens show: every paired host in pairing order, and a pairing in progress if any.
 * No hosts means not paired yet.
 */
data class SpotState(
    val hosts: List<HostSnapshot>,
    val pairing: PairingState,
) {
    val isUnpaired: Boolean get() = hosts.isEmpty()

    /** Every bot in the order the single-bot page swipes through: hosts in order, then [botOrder] within each. */
    fun botsInOrder(): List<BotSummary> = hosts.flatMap { it.bots.sortedWith(botOrder) }

    /** [key]'s place in [botsInOrder], or -1. */
    fun indexOfBot(key: BotKey): Int = botsInOrder().indexOfFirst { it.key == key }

    /**
     * Historical single-host pages for explicit legacy callers/tests, in [botOrder].
     * Production uses ui.selection.projectOverview; these indices must never select a mixed-grid page.
     * A host with no bots (or no roster yet) still gets one empty page that shows its state.
     */
    fun overviewPages(pageSize: Int = OVERVIEW_PAGE_SIZE): List<OverviewPage> {
        require(pageSize > 0)
        return hosts.flatMap { host ->
            val chunks = host.bots.sortedWith(botOrder).chunked(pageSize).ifEmpty { listOf(emptyList()) }
            chunks.mapIndexed { index, bots -> OverviewPage(host, bots, index, chunks.size) }
        }
    }

    /** Historical index in [overviewPages], or -1; not an index in the production mixed projection. */
    fun pageIndexOf(
        key: BotKey,
        pageSize: Int = OVERVIEW_PAGE_SIZE,
    ): Int = overviewPages(pageSize).indexOfFirst { page -> page.bots.any { it.key == key } }

    companion object {
        const val OVERVIEW_PAGE_SIZE = 4

        /** Within a host: pinned first, then the user's `position`, then name, then id (stable). */
        val botOrder: Comparator<BotSummary> =
            compareBy<BotSummary> { if (it.pinned) 0 else 1 }
                .thenBy { it.position }
                .thenBy { it.name }
                .thenBy { it.key.botId }
    }
}

/**
 * Historical single-host overview data, retained for explicit legacy callers/tests.
 * Production pagination uses [OverviewGridPage].
 *
 * @property pageInHost this page's index among [host]'s pages (from 0).
 * @property pagesInHost how many pages [host] has (at least 1).
 */
data class OverviewPage(
    val host: HostSnapshot,
    val bots: List<BotSummary>,
    val pageInHost: Int,
    val pagesInHost: Int,
)
