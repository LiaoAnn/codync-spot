package dev.codyncspot.data

import dev.codyncspot.model.BotSummary
import kotlinx.serialization.json.JsonObject

/** One host's bot list, built from its `events` subscription (#14; used by #17). Made per host, with its HostId. */
interface Roster {
    /** The last revision applied; a resubscription continues from it. 0 before any. */
    val rev: Long

    /** Forget everything (before subscribing again from 0). */
    fun reset()

    /** Apply one event exactly as the host sent it (`hello`, `bot`, `entry`, `icons`, `resync`…). */
    fun apply(event: JsonObject): RosterResult
}

/** Where the roster stands after an event. */
sealed interface RosterResult {
    /** The catch-up isn't finished yet. */
    data object Loading : RosterResult

    /** The visible bots and groups (not hidden or deleted, no conversation between two bots, no unknown kind). */
    data class Ready(
        val bots: List<BotSummary>,
    ) : RosterResult

    /** The host sent `resync`: [Roster.reset] and subscribe again from 0. */
    data object ResyncRequested : RosterResult
}
