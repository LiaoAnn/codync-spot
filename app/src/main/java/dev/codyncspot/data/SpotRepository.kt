package dev.codyncspot.data

import dev.codyncspot.model.HostId
import dev.codyncspot.model.SpotState
import kotlinx.coroutines.flow.StateFlow

/** What the screens read and call. Implemented by #14 (`SpotRepositoryImpl`), wired into the app by #18. */
interface SpotRepository {
    /** Every paired host and any pairing in progress. */
    val state: StateFlow<SpotState>

    /** Connect to every paired host (screen visible). */
    fun start()

    /** Disconnect from all hosts (screen gone). */
    fun stop()

    /** Pair with the host in [link] (`codync://pair?v=4…`); progress shows in [SpotState.pairing]. Never logged. */
    fun submitPairingLink(link: String)

    /** Stop a pairing in progress. */
    fun cancelPairing()

    /** Forget [host] on this Spot only (no write call to the host): disconnect and delete its saved pairing. */
    fun forget(host: HostId)
}
