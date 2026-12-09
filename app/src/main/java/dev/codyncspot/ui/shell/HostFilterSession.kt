package dev.codyncspot.ui.shell

import dev.codyncspot.data.HostFilterStore
import dev.codyncspot.model.BotKey
import dev.codyncspot.model.HostFilter
import dev.codyncspot.model.OverviewBotItem
import dev.codyncspot.model.PairingState
import dev.codyncspot.model.SpotState
import dev.codyncspot.ui.selection.normalizeHostFilter
import dev.codyncspot.ui.selection.projectOverview

/** Scope, persisted preference and navigation identity; never owns connections or changes repository state. */
internal class HostFilterSession(private val store: HostFilterStore) {
    var preferenceError: Throwable? = null
        private set
    var onPreferenceFailure: (Throwable) -> Unit = {}
    var filter: HostFilter = store.load().getOrElse {
        recordFailure(it)
        HostFilter.All
    }
        private set
    private var state = SpotState(emptyList(), PairingState.Idle)
    var projection = projectOverview(state, filter)
        private set
    var bots: List<OverviewBotItem> = emptyList()
        private set
    var route: ShellRoute = ShellNavigation.START
        private set
    private var traversal: List<BotKey>? = null

    fun bind(state: SpotState, initialized: Boolean = true) {
        this.state = state
        val normalized = normalizeHostFilter(filter, state.hosts, initialized)
        val previous = projection
        if (normalized != filter) {
            filter = normalized
            persist()
            traversal = null
            route = ShellNavigation.START
        }
        projection = projectOverview(state, filter)
        route = ShellNavigation.reconcile(route, previous, projection, traversal.orEmpty())
        if (route is ShellRoute.Overview) traversal = null
        val alive = projection.bots.associateBy { it.key }
        traversal = traversal?.filter { it in alive }
        refreshBots()
    }

    fun select(filter: HostFilter): Boolean {
        val missing = filter is HostFilter.Single && state.hosts.none { it.host.id == filter.hostId }
        if (missing || this.filter == filter) return false
        this.filter = filter
        persist()
        traversal = null
        projection = projectOverview(state, filter)
        route = ShellNavigation.overviewAt(projection, 0)
        refreshBots()
        return true
    }

    fun openBot(key: BotKey): Boolean {
        val order = if (route is ShellRoute.Bot) traversal.orEmpty() else projection.bots.map { it.key }
        if (key !in order) return false
        traversal = order
        route = ShellRoute.Bot(key)
        refreshBots()
        return true
    }

    fun showOverview(index: Int) {
        route = ShellNavigation.overviewAt(projection, index)
        traversal = null
        refreshBots()
    }

    fun selectBotIndex(index: Int) {
        bots.getOrNull(index)?.let { route = ShellRoute.Bot(it.key) }
    }

    fun back() {
        val key = (route as? ShellRoute.Bot)?.key
        route = key?.let { ShellNavigation.backFrom(it, projection) } ?: ShellNavigation.overviewAt(projection, 0)
        traversal = null
        refreshBots()
    }

    private fun refreshBots() {
        val order = traversal
        val items = projection.bots.associateBy { it.key }
        bots = if (order == null) projection.bots else order.mapNotNull { items[it] }
    }

    private fun persist() {
        store.save(filter).onFailure { recordFailure(it) }
    }

    private fun recordFailure(error: Throwable) {
        preferenceError = error
        onPreferenceFailure(error)
    }
}

/** Existing direct shell callers can omit persistence; the production app injects AndroidHostFilterStore. */
internal class TransientHostFilterStore : HostFilterStore {
    private var filter: HostFilter = HostFilter.All
    override fun load(): Result<HostFilter> = Result.success(filter)
    override fun save(filter: HostFilter): Result<Unit> {
        this.filter = filter
        return Result.success(Unit)
    }
}
