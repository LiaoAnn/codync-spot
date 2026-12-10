// Adapted from Codync v2.58.3 apps/android/core ChannelSocket.kt (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: a dialer that tests can replace, errors that never carry an address or the original
// throwable, and the host's channel path built here.

package dev.codyncspot.connection

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/** One WebSocket to a host's `/channel?v=1`: text messages only (remote-relay section 6.1). */
interface ChannelSocket {
    /** Sends one text message; an [IOException] when the socket is gone. */
    suspend fun send(text: String)

    /** The next message: [ChannelClosed] once the host closed, another [IOException] when the link failed. */
    suspend fun receive(): String

    /** Closes and releases the socket; safe to call more than once. */
    fun close(code: Int = NORMAL_CLOSE)

    companion object {
        const val NORMAL_CLOSE = 1000
    }
}

/** Opens a [ChannelSocket] to one of a host's direct addresses (`http://h:p` or `https://h`). */
fun interface SocketDialer {
    suspend fun dial(url: String): ChannelSocket
}

/** The host closed the channel with [code] (remote-relay section 7.6). */
class ChannelClosed(
    val code: Int,
) : IOException("The host closed the channel ($code)")

/** The upgrade was answered with plain HTTP [status]. */
class SocketRefused(
    val status: Int,
) : IOException("The host refused the channel ($status)")

/** `http://h:p` → `http://h:p/channel?v=1` (OkHttp upgrades it to `ws`); null for anything that isn't http(s). */
internal fun channelUrl(base: String): String? {
    val url = base.toHttpUrlOrNull() ?: return null
    return url.newBuilder().encodedPath("/channel").query("v=1").fragment(null).build().toString()
}

/**
 * Dials with OkHttp. One shared client may serve every host: closing a socket never shuts the client down.
 *
 * The client is built on first use, never in the constructor (#82): building one sets up TLS and the system trust
 * store, which is slow on the Spot, and the dialer is made on the main thread. [warm] builds it ahead of time on a
 * background thread.
 */
class OkHttpSocketDialer(
    makeClient: () -> OkHttpClient,
) : SocketDialer {
    constructor() : this(::defaultClient)

    constructor(client: OkHttpClient) : this({ client })

    private val client: OkHttpClient by lazy(makeClient)

    /** Builds the client now (call off the main thread). */
    fun warm() {
        client
    }

    @Suppress("TooGenericExceptionCaught") // Close the socket whatever stopped the upgrade, then rethrow.
    override suspend fun dial(url: String): ChannelSocket {
        val target = channelUrl(url) ?: throw IOException("Not a direct address")
        val socket = OkHttpChannelSocket(client, Request.Builder().url(target).build())
        try {
            socket.opened.await()
            return socket
        } catch (error: Throwable) {
            socket.close()
            throw error
        }
    }

    companion object {
        /** Native WebSocket pings every 15 s find a dead direct link even when the host sends nothing (section 7.6). */
        const val PING_SECONDS = 15L
        const val CONNECT_SECONDS = 10L

        /** As upstream's channel client: pings every 15 s, a 10 s connect timeout and no read timeout. */
        fun defaultClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .pingInterval(PING_SECONDS, TimeUnit.SECONDS)
                .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .build()
    }
}

private class OkHttpChannelSocket(
    client: OkHttpClient,
    request: Request,
) : ChannelSocket {
    val opened = CompletableDeferred<Unit>()
    private val incoming = Channel<String>(INCOMING_BUFFER)
    private val socket: WebSocket = client.newWebSocket(request, Listener())

    private inner class Listener : WebSocketListener() {
        override fun onOpen(
            webSocket: WebSocket,
            response: Response,
        ) {
            opened.complete(Unit)
        }

        override fun onMessage(
            webSocket: WebSocket,
            text: String,
        ) {
            if (text.length > MAX_MESSAGE || text.toByteArray().size > MAX_MESSAGE) {
                incoming.close(IOException("The host sent an oversized channel message"))
                webSocket.close(TOO_BIG, null)
                return
            }
            // OkHttp's reader thread, never the UI: waiting here slows the TCP reader instead of dropping events.
            try {
                runBlocking { incoming.send(text) }
            } catch (_: Exception) {
                webSocket.cancel()
            }
        }

        override fun onMessage(
            webSocket: WebSocket,
            bytes: ByteString,
        ) {
            incoming.close(IOException("The host sent a binary channel message"))
            webSocket.close(UNSUPPORTED_DATA, null)
        }

        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            ended(ChannelClosed(code))
            // Echo the host's code; one OkHttp won't send (a reserved code such as 1005) gets a plain 1000.
            if (runCatching { webSocket.close(code, null) }.isFailure) webSocket.close(ChannelSocket.NORMAL_CLOSE, null)
        }

        override fun onClosed(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            ended(ChannelClosed(code))
        }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: Response?,
        ) {
            // Never the throwable itself: its message may name the address.
            val failure = response?.let { SocketRefused(it.code) }
            ended(failure ?: IOException("Can't reach the host (${t.javaClass.simpleName})"))
        }
    }

    private fun ended(error: IOException) {
        opened.completeExceptionally(error)
        incoming.close(error)
    }

    override suspend fun send(text: String) {
        opened.await()
        if (!socket.send(text)) throw IOException("The channel ended")
    }

    override suspend fun receive(): String = incoming.receive()

    override fun close(code: Int) {
        // Say why (4002, 4013…); OkHttp cancels the socket if the host doesn't answer the close in time.
        if (!runCatching { socket.close(code, null) }.getOrDefault(false)) socket.cancel()
        incoming.cancel(CancellationException("Socket closed"))
        opened.cancel()
    }

    private companion object {
        const val INCOMING_BUFFER = 16

        /** One outer message is at most 1 MiB (section 7.6); a 256 KiB chunk always fits. */
        const val MAX_MESSAGE = 1024 * 1024
        const val TOO_BIG = 1009
        const val UNSUPPORTED_DATA = 1003
    }
}
