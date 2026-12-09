// Adapted from Codync v2.58.3 apps/android/core HostConnector.kt (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: direct addresses only (no relay), and a host identity failure on any address ends the
// whole race instead of letting another address win.

package dev.codyncspot.connection

import dev.codyncspot.protocol.DeviceKey
import dev.codyncspot.protocol.FrameCodec
import dev.codyncspot.protocol.ProtocolException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/**
 * Connects to one host directly (remote-relay section 7.5): every address at once, each with its own socket and
 * handshake; the first that finishes the handshake (not merely the WebSocket upgrade) wins and every other attempt
 * is closed. There is no relay to fall back to.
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
    suspend fun connect(
        target: HostTarget,
        deviceKey: DeviceKey,
        pair: Boolean,
        scope: CoroutineScope,
        onReceived: () -> Unit = {},
    ): EncryptedSession {
        if (target.urls.isEmpty()) throw IOException("No direct address")
        val (socket, codec) = race(target, deviceKey, pair)
        return EncryptedSession(socket, codec, pair, scope, onReceived).also { onReceived() }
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
    ): Won {
        var failure: Throwable? = null
        var winner: Won? = null
        try {
            coroutineScope {
                val attempts = Channel<Result<Won>>(Channel.UNLIMITED) { it.getOrNull()?.socket?.close() }
                val jobs = target.urls.map { url -> launch { attempt(url, target, deviceKey, pair, attempts) } }
                try {
                    withTimeoutOrNull(timing.raceMillis) {
                        repeat(target.urls.size) {
                            val outcome = attempts.receive()
                            outcome.getOrNull()?.let {
                                winner = it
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

    @Suppress("TooGenericExceptionCaught") // Every failure of one address is reported to the race.
    private suspend fun attempt(
        url: String,
        target: HostTarget,
        deviceKey: DeviceKey,
        pair: Boolean,
        attempts: Channel<Result<Won>>,
    ) {
        var socket: ChannelSocket? = null
        try {
            val open = dialer.dial(url)
            socket = open
            val codec = handshake(open, target, deviceKey, pair, timing.welcomeMillis)
            attempts.send(Result.success(Won(open, codec)))
            socket = null // The race owns it now.
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            attempts.send(Result.failure(error))
        } finally {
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
