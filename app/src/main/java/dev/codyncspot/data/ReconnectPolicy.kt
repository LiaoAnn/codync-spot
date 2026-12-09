package dev.codyncspot.data

import dev.codyncspot.model.HostLink

/** When one host's connection retries (#14; used by #17). One instance per host. */
interface ReconnectPolicy {
    /** How long to wait before the next attempt (1 s doubling to 30 s, full jitter; remote-relay §7.6). */
    fun nextDelayMillis(): Long

    /** A connection succeeded; once it has stayed up long enough the delays start over. */
    fun onConnected()

    /** What to do after the WebSocket closed with [code]. */
    fun onClose(code: Int): CloseOutcome
}

/** What a close code means. */
sealed interface CloseOutcome {
    /** Wait [ReconnectPolicy.nextDelayMillis], then reconnect (any other code, or a network error). */
    data object Backoff : CloseOutcome

    /** Reconnect at once: 4011 (rekey) and 4100 (paired, reconnect normally). */
    data object ReconnectNow : CloseOutcome

    /** Don't retry; show [link]: 4001 / 4003 / 4410 need pairing, 4400 needs an update. */
    data class Stop(
        val link: HostLink,
    ) : CloseOutcome
}
