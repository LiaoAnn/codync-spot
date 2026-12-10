package dev.codyncspot.data

import dev.codyncspot.model.BotSummary
import dev.codyncspot.model.HostId

/**
 * The last roster each computer sent, kept so the next launch can show it at once, dimmed as old data, while the
 * connection comes up (#82). Holds only what the screens draw ([BotSummary]: id, name, status, dot, look, order) and
 * when the computer was last heard from. Never a key, link, address or token.
 */
interface RosterCache {
    /** Every saved roster; empty when there is none or it can't be read (never throws). */
    fun load(): Map<HostId, CachedRoster>

    /** Replaces everything saved with [rosters] (best effort: a failure is dropped, never thrown). */
    fun save(rosters: Map<HostId, CachedRoster>)
}

/**
 * One computer's saved roster.
 *
 * @property lastSeenMillis when the computer last sent anything ([Clock]); null if unknown.
 */
data class CachedRoster(
    val bots: List<BotSummary>,
    val lastSeenMillis: Long?,
)

/** No saving: every launch waits for the live roster (tests, and the default). */
object NoRosterCache : RosterCache {
    override fun load(): Map<HostId, CachedRoster> = emptyMap()

    override fun save(rosters: Map<HostId, CachedRoster>) = Unit
}
