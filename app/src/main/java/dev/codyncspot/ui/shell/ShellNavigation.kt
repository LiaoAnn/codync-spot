package dev.codyncspot.ui.shell

import dev.codyncspot.model.BotKey
import dev.codyncspot.model.HostId
import dev.codyncspot.model.SpotState

/** Where the shell is: an overview page or one bot's page. */
internal sealed interface ShellRoute {
    /** Overview page [pageIndex] of [SpotState.overviewPages]: page [pageInHost] of [host] (null with no hosts). */
    data class Overview(
        val pageIndex: Int,
        val host: HostId?,
        val pageInHost: Int,
    ) : ShellRoute

    /** The single-bot page of [key]. */
    data class Bot(
        val key: BotKey,
    ) : ShellRoute
}

/** The shell's navigation rules, on the model alone (no views), so each rule is a plain unit test. */
internal object ShellNavigation {
    val START = ShellRoute.Overview(0, null, 0)

    /** Overview page [index] (clamped) of [state]. */
    fun overviewAt(
        state: SpotState,
        index: Int,
    ): ShellRoute.Overview {
        val pages = state.overviewPages()
        if (pages.isEmpty()) return START
        val i = index.coerceIn(0, pages.lastIndex)
        return ShellRoute.Overview(i, pages[i].host.host.id, pages[i].pageInHost)
    }

    /** Back from [key]'s page (swipe down or system back): the overview page holding it. */
    fun backFrom(
        key: BotKey,
        state: SpotState,
    ): ShellRoute.Overview {
        val index = state.pageIndexOf(key)
        if (index >= 0) return overviewAt(state, index)
        return firstPageOf(key.host, state) ?: overviewAt(state, 0)
    }

    /**
     * Where to be after the roster went from [old] to [new]. A bot page stays on its [BotKey] wherever it moved; a
     * removed bot gives way to its neighbour on the same host (the next one, else the previous one), and to that host's
     * overview when none is left; a forgotten host to the overview page now at the old place. An overview page stays
     * on its host and page within the host (clamped), else on its old place (clamped).
     */
    fun reconcile(
        route: ShellRoute,
        old: SpotState?,
        new: SpotState,
    ): ShellRoute =
        when (route) {
            is ShellRoute.Overview -> reconcileOverview(route, new)
            is ShellRoute.Bot -> reconcileBot(route, old, new)
        }

    private fun reconcileOverview(
        route: ShellRoute.Overview,
        new: SpotState,
    ): ShellRoute.Overview {
        val pages = new.overviewPages()
        val hostPages = pages.indices.filter { pages[it].host.host.id == route.host }
        val index = if (hostPages.isEmpty()) {
            route.pageIndex
        } else {
            hostPages[
                route.pageInHost.coerceIn(
                    0,
                    hostPages.lastIndex,
                ),
            ]
        }
        return overviewAt(new, index)
    }

    private fun reconcileBot(
        route: ShellRoute.Bot,
        old: SpotState?,
        new: SpotState,
    ): ShellRoute {
        if (new.indexOfBot(route.key) >= 0) return route
        val neighbour = old?.let { neighbourOf(route.key, it, new) }
        return when {
            neighbour != null -> ShellRoute.Bot(neighbour)
            else -> firstPageOf(route.key.host, new) ?: overviewAt(new, maxOf(old?.pageIndexOf(route.key) ?: 0, 0))
        }
    }

    /** The bot after [key] on its host as [old] ordered them, else the one before, that is still in [new]. */
    private fun neighbourOf(
        key: BotKey,
        old: SpotState,
        new: SpotState,
    ): BotKey? {
        val before = old.hosts.firstOrNull { it.host.id == key.host }?.bots?.sortedWith(SpotState.botOrder).orEmpty()
        val alive = new.hosts.firstOrNull { it.host.id == key.host }?.bots?.map { it.key }?.toSet().orEmpty()
        val at = before.indexOfFirst { it.key == key }
        val candidates = if (at < 0) emptyList() else before.drop(at + 1) + before.take(at).asReversed()
        return candidates.firstOrNull { it.key in alive }?.key
    }

    private fun firstPageOf(
        host: HostId,
        state: SpotState,
    ): ShellRoute.Overview? {
        val index = state.overviewPages().indexOfFirst { it.host.host.id == host }
        return if (index < 0) null else overviewAt(state, index)
    }
}
