package dev.codyncspot.model

/** Adding a host, apart from the hosts already paired ([SpotState.hosts]). */
sealed interface PairingState {
    /** No pairing going on. */
    data object Idle : PairingState

    /** Waiting for a pairing link to come in (how it comes is #18's). */
    data object WaitingForLink : PairingState

    /** Connecting to the host named in the link. */
    data class Contacting(
        val hostName: String,
    ) : PairingState

    /** The host asks its user; both sides show [checkCode] (6 digits) to compare. */
    data class AwaitingApproval(
        val hostName: String,
        val checkCode: String,
    ) : PairingState

    /** Paired; shown briefly. */
    data class Paired(
        val hostName: String,
    ) : PairingState

    /** Pairing failed. */
    data class Failed(
        val reason: PairFailure,
    ) : PairingState
}

/** Why pairing failed, each with its own message on screen. */
enum class PairFailure {
    /** The code expired or was already used (403 "expired"). */
    EXPIRED,

    /** The user turned the Spot away on the host. */
    DENIED,

    /** The host is in a Codync account: devices without one can't pair (403). */
    IN_ACCOUNT,

    /** Too many tries (`reject rateLimited`). */
    RATE_LIMITED,

    /** The host has no open pairing code (`reject pairingClosed`). */
    CLOSED,

    /** None of the link's addresses answered. */
    UNREACHABLE,

    /** Not a valid `codync://pair?v=4` link. */
    BAD_LINK,

    /** The link or host is a version this app can't pair with. */
    UPDATE_NEEDED,

    /** More hosts than this app keeps (#14 sets the limit). */
    TOO_MANY_HOSTS,

    /** This host is already paired and connected. */
    ALREADY_PAIRED,
}
