package dev.codyncspot.roster

import dev.codyncspot.data.Clock
import dev.codyncspot.data.CloseOutcome
import dev.codyncspot.data.ReconnectPolicy
import dev.codyncspot.model.HostLink
import dev.codyncspot.model.PairingLoss
import dev.codyncspot.model.UpdateSide
import kotlin.random.Random

/** Independent per-host full-jitter backoff; no sleeping or timers. */
class ReconnectPolicyImpl(
    private val clock: Clock,
    private val random: Random = Random.Default,
) : ReconnectPolicy {
    private var cap = INITIAL_DELAY
    private var connectedAt: Long? = null

    override fun nextDelayMillis(): Long {
        resetIfStable()
        connectedAt = null
        return random.nextLong(cap).also { cap = (cap * 2).coerceAtMost(MAX_DELAY) }
    }

    override fun onConnected() {
        connectedAt = clock.nowMillis()
    }

    override fun onClose(code: Int): CloseOutcome {
        resetIfStable()
        connectedAt = null
        return when (code) {
            REVOKED, REMOVED -> CloseOutcome.Stop(HostLink.NeedsPairing(PairingLoss.REVOKED))
            EXPIRED -> CloseOutcome.Stop(HostLink.NeedsPairing(PairingLoss.EXPIRED))
            UPDATE_NEEDED -> CloseOutcome.Stop(HostLink.UpdateNeeded(UpdateSide.APP))
            REKEY, PAIRED -> CloseOutcome.ReconnectNow
            else -> CloseOutcome.Backoff
        }
    }

    private fun resetIfStable() {
        connectedAt?.let {
            if (clock.nowMillis() - it >= STABLE_MILLIS) cap = INITIAL_DELAY
        }
    }

    private companion object {
        const val REVOKED = 4001
        const val REMOVED = 4003
        const val EXPIRED = 4410
        const val UPDATE_NEEDED = 4400
        const val REKEY = 4011
        const val PAIRED = 4100
        const val INITIAL_DELAY = 1000L
        const val MAX_DELAY = 30000L
        const val STABLE_MILLIS = 60000L
    }
}
