package dev.codyncspot.connection

/**
 * What one host's connection reports for the startup timing (#82): which step it reached and how long the handshake's
 * crypto took. Numbers only: no address, key or name is ever passed. Called from connection threads.
 */
interface ConnectionEvents {
    /** Fresh observer for a reconnect/session, distinct from the legacy first-value summary. */
    fun newAttempt(): AttemptTrace = AttemptTrace.NONE

    /** A WebSocket to one of the host's addresses opened. */
    fun socketOpened() = Unit

    /** One address failed (refused, timed out, rejected) before any handshake finished. */
    fun attemptFailed() = Unit

    /**
     * A handshake finished and won the race.
     *
     * @param helloMillis making `hello`: the ephemeral X-Wing key and the Ed25519 signature.
     * @param finishMillis checking `welcome`: the signature and the X-Wing decapsulation.
     */
    fun secured(
        helloMillis: Long,
        finishMillis: Long,
    ) = Unit

    /** The host answered `hello`. */
    fun helloAnswered() = Unit

    /** The first full roster arrived. */
    fun rosterReady() = Unit

    companion object {
        val NONE = object : ConnectionEvents {}
    }
}
