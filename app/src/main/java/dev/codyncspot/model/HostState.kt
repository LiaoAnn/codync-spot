package dev.codyncspot.model

/** One host's connection, as its screens show it. Each host has its own; one host's trouble never touches another. */
sealed interface HostLink {
    /** Connecting or reconnecting (also before the first roster arrives). */
    data object Connecting : HostLink

    /** Connected; the roster follows the host's pushes. */
    data object Connected : HostLink

    /** Unreachable; it keeps retrying. The last bots stay on screen, marked as old. */
    data object Offline : HostLink

    /** This Spot must pair with the host again (no retries until it does). */
    data class NeedsPairing(
        val reason: PairingLoss,
    ) : HostLink

    /** The host's or this app's version is too old for the other (close code 4400). */
    data class UpdateNeeded(
        val side: UpdateSide,
    ) : HostLink
}

/** Why a host needs pairing again. */
enum class PairingLoss {
    /** The user removed this Spot on the host (close 4001 / 4003). */
    REVOKED,

    /** The pairing ran out (close 4410). */
    EXPIRED,

    /** The host's signing key changed (`welcome.sig` didn't verify with the pinned key). */
    IDENTITY_CHANGED,
}

/** Which side has to update. */
enum class UpdateSide { HOST, APP }

/**
 * One host as the screens show it.
 *
 * @property bots the last roster received, kept while [link] isn't [HostLink.Connected] (then shown as old data).
 * @property rosterReady false until the first catch-up finished; [bots] may be partial before that.
 * @property lastSeenMillis when the host last sent anything ([dev.codyncspot.data.Clock]); null if never.
 */
data class HostSnapshot(
    val host: HostRef,
    val link: HostLink,
    val bots: List<BotSummary>,
    val rosterReady: Boolean,
    val lastSeenMillis: Long?,
)
