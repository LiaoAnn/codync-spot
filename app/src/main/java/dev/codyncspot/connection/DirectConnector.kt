// Adapted from Codync v2.58.3 apps/android/core HostConnector.kt (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: direct addresses only (no relay), and a host identity failure on any address ends the
// whole race instead of letting another address win; one handshake at a time per host while it is going well (#82).

package dev.codyncspot.connection

import dev.codyncspot.protocol.DeviceKey
import dev.codyncspot.protocol.FrameCodec
import dev.codyncspot.protocol.ProtocolException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Connects to one host directly (remote-relay section 7.5): every address at once, each with its own socket and
 * handshake; the first that finishes the handshake (not merely the WebSocket upgrade) wins and every other attempt
 * is closed. There is no relay to fall back to.
 *
 * The handshake is the expensive part on the Spot (X-Wing and Ed25519 in pure Java on a slow 32-bit CPU), and a host
 * usually has several addresses that all answer (its tailnet name, tailnet address and LAN addresses). So every
 * address is dialled at once, but only the first socket to open starts its handshake at once; another opened socket
 * starts its own when that one fails, or after [ConnectionTiming.handshakeGraceMillis] if it is still going. A stalled
 * address costs at most the grace, and a healthy start does one handshake instead of one per address (#82).
 */
internal class DirectConnector(
    private val dialer: SocketDialer,
    val timing: ConnectionTiming,
) {
    /**
     * A session on [scope] to the host [target] names, at one of its addresses. Fails with the most telling error:
     * a host identity change at once, else a host's own answer (reject, close, protocol error) over an address that
     * didn't answer.
     */
    @Suppress("LongParameterList") // Where, as whom, which mode, whose scope, and its two observers.
    suspend fun connect(
        target: HostTarget,
        deviceKey: DeviceKey,
        pair: Boolean,
        scope: CoroutineScope,
        onReceived: () -> Unit = {},
        events: ConnectionEvents = ConnectionEvents.NONE,
        trace: AttemptTrace = AttemptTrace.NONE,
    ): EncryptedSession {
        if (target.urls.isEmpty()) throw IOException("No direct address")
        val (socket, codec) = race(target, deviceKey, pair, events, trace)
        trace.mark(AttemptTrace.Phase.RACE_FINALIZED)
        return EncryptedSession(socket, codec, pair, scope, onReceived, trace).also { onReceived() }
    }

    private data class Won(
        val socket: ChannelSocket,
        val codec: FrameCodec,
    )

    @Suppress("TooGenericExceptionCaught") // Whatever ends the race, a winner already taken is closed.
    private suspend fun race(
        target: HostTarget,
        deviceKey: DeviceKey,
        pair: Boolean,
        events: ConnectionEvents,
        trace: AttemptTrace,
    ): Won {
        var failure: Throwable? = null
        var winner: Won? = null
        try {
            coroutineScope {
                val attempts = Channel<Result<Won>>(Channel.UNLIMITED) { it.getOrNull()?.socket?.close() }
                val turn = Mutex()
                val jobs = target.urls.map { url ->
                    launch { attempt(url, Attempt(target, deviceKey, pair, turn, events, trace), attempts) }
                }
                try {
                    withTimeoutOrNull(timing.raceMillis) {
                        repeat(target.urls.size) {
                            val outcome = attempts.receive()
                            outcome.getOrNull()?.let {
                                winner = it
                                trace.mark(AttemptTrace.Phase.RACE_WINNER)
                                return@withTimeoutOrNull
                            }
                            val error = requireNotNull(outcome.exceptionOrNull())
                            failure = moreTelling(failure, error)
                            if (error.isIdentityChange) return@withTimeoutOrNull
                        }
                    }
                } finally {
                    jobs.forEach { it.cancel() }
                    attempts.cancel()
                }
            }
        } catch (error: Throwable) {
            winner?.socket?.close()
            throw error
        }
        return winner ?: throw failure ?: DeadlineExceeded("connect")
    }

    /** What every address of one race shares: [turn] is held by the handshake going on now. */
    private class Attempt(
        val target: HostTarget,
        val deviceKey: DeviceKey,
        val pair: Boolean,
        val turn: Mutex,
        val events: ConnectionEvents,
        val trace: AttemptTrace,
    )

    @Suppress("TooGenericExceptionCaught") // Every failure of one address is reported to the race.
    private suspend fun attempt(
        url: String,
        race: Attempt,
        attempts: Channel<Result<Won>>,
    ) {
        var socket: ChannelSocket? = null
        var holding = false
        try {
            val open = dialer.dial(url)
            socket = open
            race.events.socketOpened()
            holding = withTimeoutOrNull(timing.handshakeGraceMillis) { race.turn.lock() } != null
            val codec =
                handshake(open, race.target, race.deviceKey, race.pair, timing.welcomeMillis) { hello, finish ->
                    race.trace.mark(AttemptTrace.Phase.SECURED)
                    race.events.secured(hello, finish)
                }
            // A winner keeps the turn: the race is over, no other handshake needs to start.
            holding = false
            attempts.send(Result.success(Won(open, codec)))
            socket = null // The race owns it now.
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            race.events.attemptFailed()
            attempts.send(Result.failure(error))
        } finally {
            if (holding) race.turn.unlock()
            socket?.close()
        }
    }

    private companion object {
        val Throwable.isIdentityChange: Boolean
            get() = this is ProtocolException && kind == ProtocolException.Kind.IdentityChanged

        /** Most telling first: an identity change, the host's own answer, a protocol error; then no answer. */
        val ranking: List<(Throwable) -> Boolean> = listOf(
            { it.isIdentityChange },
            { it is HostRejected || it is ChannelClosed || it is SocketRefused },
            { it is ProtocolException },
        )

        fun rank(error: Throwable): Int = ranking.indexOfFirst { it(error) }.let { if (it < 0) ranking.size else it }

        fun moreTelling(
            current: Throwable?,
            next: Throwable,
        ): Throwable = if (current == null || rank(next) < rank(current)) next else current
    }
}
