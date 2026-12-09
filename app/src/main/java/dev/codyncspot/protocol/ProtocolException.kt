package dev.codyncspot.protocol

/**
 * Everything the protocol package refuses. Messages never contain keys, codes, links or addresses, so callers may log
 * them. [kind] tells the connection layer (#17) what to do: see each value.
 */
open class ProtocolException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind {
        /** A field is missing, has the wrong length or shape (`ek`, `ct`, `sig`, frame `c`/`d`): close `4002`. */
        Malformed,

        /** A frame counter is not exactly the next one (skipped or repeated): close `4002`. */
        OutOfOrder,

        /** A frame's ChaCha20-Poly1305 tag does not verify: close `4002`. */
        Authentication,

        /** A reassembled message passes its limit: close `4013`. */
        TooLarge,

        /** `welcome.sig` is not by the host key pinned at pairing: pair again, never retry it on another route. */
        IdentityChanged,

        /** This side's counter would pass 2^32: reconnect for fresh keys. */
        RekeyNeeded,
    }
}

/** Why a pairing link can't be used. The text shown for each [problem] is the UI's choice. */
class PairingLinkException(val problem: Problem) :
    ProtocolException(Kind.Malformed, "Pairing link refused: ${problem.name}") {
    enum class Problem {
        /** Not a `codync://pair?…` link at all. */
        NotPairingLink,

        /** `v` is missing or not 4: update Codync on the computer, then show a new code. */
        UpdateHost,

        /** A field is missing or wrong, or `id` is not the computer id of `sk`. */
        Damaged,

        /** No direct address left (the Codync cloud is never used): the computer must be reachable directly. */
        NoDirectAddress,
    }
}

internal fun protocolError(kind: ProtocolException.Kind, message: String): Nothing =
    throw ProtocolException(kind, message)

internal fun malformed(message: String): Nothing = protocolError(ProtocolException.Kind.Malformed, message)
