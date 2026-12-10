package dev.codyncspot.spot

import dev.codyncspot.data.CachedRoster
import dev.codyncspot.data.NoRosterCache
import dev.codyncspot.data.RosterCache
import dev.codyncspot.model.HostId
import dev.codyncspot.model.HostSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext

/**
 * The repository's saved rosters (#82): which hosts still show their saved bots, and keeping [cache] up to date with
 * the live ones. Not thread-safe: the repository calls it under its lock. Writes run on [background], one at a time,
 * newest wins.
 */
internal class SavedRosters(
    private val cache: RosterCache,
    background: CoroutineContext,
) {
    private var saved: Map<HostId, CachedRoster> = emptyMap()
    private var loaded = false

    /** Hosts whose live roster arrived in this run: they show only live data from then on. */
    private val live = mutableSetOf<HostId>()
    private val latest = mutableMapOf<HostId, HostSnapshot>()

    private val pending = MutableStateFlow<Map<HostId, CachedRoster>?>(null)
    private val flush = Channel<Unit>(Channel.CONFLATED)
    private val writer = CoroutineScope(background + SupervisorJob()).launch(start = CoroutineStart.LAZY) {
        pending.collect { rosters ->
            if (rosters != null) {
                cache.save(rosters)
                // While bots keep changing, at most one write (with its fsync) per interval; newer rosters wait,
                // conflated. Stopping or forgetting a computer writes at once.
                withTimeoutOrNull(SAVE_INTERVAL_MILLIS) { flush.receive() }
            }
        }
    }

    /** A new run over the paired [hosts]: every one shows its saved bots again until its live roster arrives. */
    fun begin(hosts: Set<HostId>): Int {
        live.clear()
        latest.clear()
        // Within one process the memory copy is the newest (a save may still be on its way to disk).
        if (!loaded) saved = cache.load()
        loaded = true
        val kept = saved.filterKeys { it in hosts }
        if (kept.size != saved.size) {
            // A computer no longer paired (forgotten, or its pairing data was lost): its bots leave the device.
            saved = kept
            write()
        }
        return saved.size
    }

    /** [snapshot] as the screens show it: the saved bots until this run's live roster arrived. */
    fun present(snapshot: HostSnapshot): HostSnapshot =
        if (snapshot.host.id in live) snapshot else SavedRosterOverlay.apply(snapshot, saved[snapshot.host.id])

    /** Every snapshot a connection sends. Saves the live roster when its bots changed. */
    fun observe(snapshot: HostSnapshot) {
        val id = snapshot.host.id
        latest[id] = snapshot
        // Only a finished roster is saved: a new connection (e.g. after re-pairing) starts with none.
        if (!snapshot.rosterReady) return
        if (live.add(id) || snapshot.bots != saved[id]?.bots) remember(id, snapshot)
    }

    /** The run ends: keep the newest "last heard from" for the next launch's "最後更新". */
    fun end() {
        live.forEach { id -> latest[id]?.takeIf { it.rosterReady }?.let { remember(id, it) } }
        flush.trySend(Unit)
    }

    /** A forgotten computer's bots don't stay on the device. */
    fun forget(id: HostId) {
        live.remove(id)
        latest.remove(id)
        if (id in saved) {
            saved = saved - id
            write()
            flush.trySend(Unit)
        }
    }

    private fun remember(
        id: HostId,
        snapshot: HostSnapshot,
    ) {
        val roster = CachedRoster(snapshot.bots, snapshot.lastSeenMillis)
        if (saved[id] == roster) return
        saved = saved + (id to roster)
        write()
    }

    private fun write() {
        if (cache === NoRosterCache) return
        pending.value = saved
        writer.start()
    }

    private companion object {
        const val SAVE_INTERVAL_MILLIS = 10_000L
    }
}
