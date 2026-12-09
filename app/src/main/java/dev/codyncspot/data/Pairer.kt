package dev.codyncspot.data

import dev.codyncspot.model.PairFailure
import dev.codyncspot.model.PairingState

/** Pairs with one host from a pairing link (#17). */
interface Pairer {
    /**
     * Pair with the host in [link] using this Spot's [deviceSeed]; report progress ([PairingState.Contacting],
     * [PairingState.AwaitingApproval]) through [onState]. Saving the result is the caller's (#14).
     */
    suspend fun pair(
        link: String,
        deviceSeed: ByteArray,
        onState: (PairingState) -> Unit,
    ): PairResult
}

/** How a pairing ended. */
sealed interface PairResult {
    data class Paired(
        val host: PairedHost,
    ) : PairResult

    data class Failed(
        val reason: PairFailure,
    ) : PairResult
}
