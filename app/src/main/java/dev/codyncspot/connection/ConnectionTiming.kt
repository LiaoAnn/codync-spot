package dev.codyncspot.connection

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import java.io.IOException

/**
 * How long each step may take. The defaults are upstream's (v2.58.3 apps/android `HostConnector`,
 * `EncryptedChannel`): the Spot has no relay to fall back to, so the direct race gets upstream's direct-only 15 s,
 * not the 1.5 s it gives before trying the relay.
 *
 * @property raceMillis every address is tried at once; the first finished handshake wins within this.
 * @property welcomeMillis one address's wait for `welcome` after `hello` (remote-relay section 6.2).
 * @property handshakeGraceMillis how long an opened socket waits for another address's handshake (still going) before
 *   starting its own; a failed handshake hands over at once (#82).
 * @property callMillis one RPC (`hello`).
 * @property pairMillis the `pair` call, which waits while the computer asks its user (it gives up after 90 s).
 */
data class ConnectionTiming(
    val raceMillis: Long = 15_000,
    val welcomeMillis: Long = 10_000,
    val handshakeGraceMillis: Long = 1_500,
    val callMillis: Long = 20_000,
    val pairMillis: Long = 150_000,
)

/** A step ran out of time. An [IOException], not a cancellation, so it fails like any other link error. */
class DeadlineExceeded(
    step: String,
) : IOException("$step timed out")

/** `withTimeout` that fails with [DeadlineExceeded]; the caller's own cancellation still cancels. */
internal suspend fun <T> deadline(
    millis: Long,
    step: String,
    block: suspend CoroutineScope.() -> T,
): T =
    try {
        withTimeout(millis, block)
    } catch (timeout: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        throw DeadlineExceeded(step).apply { initCause(timeout) }
    }

/**
 * The host's plaintext `reject` (remote-relay section 6.1). Unsigned: it only says why, never what to trust.
 *
 * @property code `unauthorized`, `revoked`, `leaseExpired`, `badSignature`, `unsupportedVersion`, `pairingClosed`,
 *   `rateLimited`, or one this app doesn't know.
 * @property hostVersion `unsupportedVersion`'s `version`: a host from before 2.58.1 sends none.
 */
class HostRejected(
    val code: String?,
    val hostVersion: String?,
) : IOException("The host turned the channel away (${code?.takeIf { it in KNOWN } ?: "other"})") {
    /** The close code the host sends after this reject (upstream `RejectCode::close_code`); null if unknown. */
    val closeCode: Int?
        get() =
            when (code) {
                "unauthorized", "leaseExpired", "badSignature" -> UNAUTHORIZED
                "revoked" -> REVOKED
                "rateLimited" -> RATE_LIMITED
                "unsupportedVersion" -> UNSUPPORTED_VERSION
                "pairingClosed" -> PAIRING_EXPIRED
                else -> null
            }

    private companion object {
        /** Only these reach a message: anything else the host sent stays out of logs. */
        val KNOWN = setOf(
            "unauthorized",
            "revoked",
            "leaseExpired",
            "badSignature",
            "unsupportedVersion",
            "pairingClosed",
            "rateLimited",
        )
        const val UNAUTHORIZED = 4001
        const val REVOKED = 4003
        const val RATE_LIMITED = 4008
        const val UNSUPPORTED_VERSION = 4400
        const val PAIRING_EXPIRED = 4410
    }
}

/**
 * An inner RPC `err` (remote-relay section 6.5): the answer to one request, not a broken link. [hostMessage] stays
 * inside the app (pairing tells its 403s apart by it) and is not part of [message].
 */
class RpcError(
    val status: Int,
    val hostMessage: String?,
) : IOException("The host answered $status")
