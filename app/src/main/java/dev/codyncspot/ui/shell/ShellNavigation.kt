package dev.codyncspot.ui.shell

import dev.codyncspot.model.BotKey
import dev.codyncspot.model.OverviewProjection
import dev.codyncspot.ui.selection.anchoredPageIndex
import dev.codyncspot.ui.selection.pageIndexOf

/** UI identity is a full BotKey, never a host-local page number. */
internal sealed interface ShellRoute {
    data class Overview(val pageIndex: Int, val anchor: BotKey? = null) : ShellRoute
    data class Bot(val key: BotKey) : ShellRoute
}

internal object ShellNavigation {
    val START = ShellRoute.Overview(0)

    fun overviewAt(projection: OverviewProjection, index: Int): ShellRoute.Overview {
        if (projection.pages.isEmpty()) return START
        val at = index.coerceIn(0, projection.pages.lastIndex)
        return ShellRoute.Overview(at, projection.pages[at].slots.firstNotNullOfOrNull { it?.key })
    }

    fun backFrom(key: BotKey, projection: OverviewProjection): ShellRoute.Overview =
        overviewAt(projection, projection.pageIndexOf(key).coerceAtLeast(0))

    fun reconcile(
        route: ShellRoute,
        previous: OverviewProjection,
        next: OverviewProjection,
        traversal: List<BotKey>,
    ): ShellRoute = when (route) {
        is ShellRoute.Overview -> overviewAt(
            next,
            next.anchoredPageIndex(previous.pages.getOrNull(route.pageIndex), route.pageIndex),
        )
        is ShellRoute.Bot -> {
            val alive = next.bots.map { it.key }.toSet()
            if (route.key in alive && route.key in traversal) {
                route
            } else {
                val at = traversal.indexOf(route.key)
                val candidates = if (at < 0) emptyList() else traversal.drop(at + 1) + traversal.take(at).asReversed()
                candidates.firstOrNull { it in alive }?.let { ShellRoute.Bot(it) } ?: overviewAt(next, 0)
            }
        }
    }
}
