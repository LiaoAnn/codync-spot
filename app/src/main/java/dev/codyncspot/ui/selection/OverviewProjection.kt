package dev.codyncspot.ui.selection

import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.HostHealthSummary
import dev.codyncspot.model.HostSnapshot
import dev.codyncspot.model.OverviewBotItem
import dev.codyncspot.model.OverviewGridPage
import dev.codyncspot.model.OverviewProjection
import dev.codyncspot.model.SpotState

/** A saved host is invalid only after loading the paired-host list, never merely because it is offline. */
fun normalizeHostFilter(
    filter: HostFilter,
    hosts: List<HostSnapshot>,
    initialized: Boolean,
): HostFilter =
    if (initialized && filter is HostFilter.Single && hosts.none { it.host.id == filter.hostId }) {
        HostFilter.All
    } else {
        filter
    }

/** Pure projection; caller normalizes only once credential initialization has completed. */
fun projectOverview(
    state: SpotState,
    filter: HostFilter = HostFilter.All,
): OverviewProjection {
    val hosts = state.hosts.filter { filter == HostFilter.All || (filter as HostFilter.Single).hostId == it.host.id }
    val pairingOrder = state.hosts.mapIndexed { index, host -> host.host.id to index }.toMap()
    val order =
        compareBy<OverviewBotItem> { !it.isFresh }
            .thenBy { priority(it.bot) }
            .thenBy { !it.bot.pinned }
            .thenBy { pairingOrder.getValue(it.key.host) }
            .thenBy { it.bot.position }
            .thenBy { it.bot.name }
            .thenBy { it.key.host.computerId }
            .thenBy { it.key.botId }
    val bots = hosts.flatMap { host -> host.bots.map { OverviewBotItem(it, host) } }.sortedWith(order)
    val chunks = bots.chunked(OverviewGridPage.SLOT_COUNT).ifEmpty {
        if (hosts.isEmpty()) emptyList() else listOf(emptyList())
    }
    val pages = chunks.map { chunk ->
        OverviewGridPage(filter, List(OverviewGridPage.SLOT_COUNT) { chunk.getOrNull(it) })
    }
    return OverviewProjection(filter, bots, pages, HostHealthSummary(hosts))
}

private enum class Priority { NEEDS_YOU, FAILED, WORKING, IDLE, OTHER }

private fun priority(bot: BotSummary): Priority =
    when {
        bot.status == BotStatus.NEEDS_YOU || bot.dot == BotDot.NEEDS_YOU -> Priority.NEEDS_YOU
        bot.status == BotStatus.FAILED || bot.dot == BotDot.FAILED -> Priority.FAILED
        bot.status == BotStatus.WORKING -> Priority.WORKING
        bot.status == BotStatus.IDLE -> Priority.IDLE
        else -> Priority.OTHER
    }

/** Full identity is essential: the same bot ID on another host is a different slot. */
fun OverviewProjection.pageIndexOf(key: BotKey): Int =
    pages.indexOfFirst { page -> page.slots.any { it?.key == key } }

/** First surviving previous slot anchors updates; -1 means there are no pages (the unpaired screen). */
fun OverviewProjection.anchoredPageIndex(
    previous: OverviewGridPage?,
    previousIndex: Int,
): Int {
    if (pages.isEmpty()) return -1
    val anchored = previous?.slots?.filterNotNull()?.firstNotNullOfOrNull { item ->
        pageIndexOf(item.key).takeIf { it >= 0 }
    }
    return anchored ?: previousIndex.coerceIn(pages.indices)
}
