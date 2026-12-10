package dev.codyncspot.ui.shell

import dev.codyncspot.model.BotKey
import dev.codyncspot.model.OverviewProjection
import dev.codyncspot.ui.selection.pageIndexOf

/** UI identity is a full BotKey on a bot page; the overview is where the user left it, a page number (#84). */
internal sealed interface ShellRoute {
    data class Overview(val pageIndex: Int) : ShellRoute
    data class Bot(val key: BotKey) : ShellRoute
}

internal object ShellNavigation {
    val START = ShellRoute.Overview(0)

    fun overviewAt(projection: OverviewProjection, index: Int): ShellRoute.Overview {
        if (projection.pages.isEmpty()) return START
        return ShellRoute.Overview(index.coerceIn(0, projection.pages.lastIndex))
    }

    fun backFrom(key: BotKey, projection: OverviewProjection): ShellRoute.Overview =
        overviewAt(projection, projection.pageIndexOf(key).coerceAtLeast(0))

    /**
     * A roster update never moves the overview (#84): the mixed order re-sorts on every status change and on every
     * computer going offline or coming back, so following a bot would page on its own. Only a page that is gone falls
     * back to the last one. A bot page keeps its bot, or goes to a neighbour in the frozen order when the bot is gone.
     */
    fun reconcile(
        route: ShellRoute,
        next: OverviewProjection,
        traversal: List<BotKey>,
    ): ShellRoute = when (route) {
        is ShellRoute.Overview -> overviewAt(next, route.pageIndex)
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
