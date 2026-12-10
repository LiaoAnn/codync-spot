// Adapted from Codync v2.58.3 apps/android/core EncryptedChannel.kt (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: direct connections only (no relay, mailbox or presence), read-only methods, a session
// that is never reused after any failure, and protocol errors closed with their own codes.

package dev.codyncspot.connection

import dev.codyncspot.protocol.DeviceKey
import dev.codyncspot.protocol.Frame
import dev.codyncspot.protocol.FrameCodec
import dev.codyncspot.protocol.Handshake
import dev.codyncspot.protocol.ProtocolException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Which host a connection must reach and where: what pairing pinned (or the link names, while pairing). */
internal data class HostTarget(
    val computerId: String,
    val signKey: String,
    val urls: List<String>,
) {
    override fun toString(): String = "HostTarget(urls=${urls.size})"
}

/**
 * Sends `hello` on [socket] and waits for `welcome` (remote-relay section 6.2). A `reject` is [HostRejected]; a
 * `welcome` not signed by [target]'s key is [ProtocolException.Kind.IdentityChanged].
 */
@Suppress("LongParameterList") // The race's per-address inputs, plus the timing observer (#82).
internal suspend fun handshake(
    socket: ChannelSocket,
    target: HostTarget,
    deviceKey: DeviceKey,
    pair: Boolean,
    welcomeMillis: Long,
    timed: (helloMillis: Long, finishMillis: Long) -> Unit = { _, _ -> },
): FrameCodec {
    val started = System.nanoTime()
    val handshake = Handshake(target.computerId, target.signKey, deviceKey)
    val hello = handshake.hello(pair).toString()
    val helloNanos = System.nanoTime() - started
    socket.send(hello)
    val reply = parseObject(deadline(welcomeMillis, "welcome") { socket.receive() })
    return when (reply.text("t")) {
        "welcome" -> {
            val received = System.nanoTime()
            FrameCodec(handshake.finish(reply)).also {
                timed(helloNanos / NANOS_PER_MILLI, (System.nanoTime() - received) / NANOS_PER_MILLI)
            }
        }
        "reject" -> throw HostRejected(reply.text("code"), reply.text("version"))
        else -> malformed("Expected welcome")
    }
}

/**
 * One encrypted channel after the handshake: one writer (frames go out in counter order), one reader that hands each
 * answer to its request by id. Any failure ends it for good, with [ended] saying why; a new connection gets a new
 * session. [onReceived] runs for every message the host sent that decrypted.
 *
 * A pairing session sends one `pair` and nothing else; a normal one sends `hello`, the `events` subscription and
 * `cancel` (read only: AGENTS.md rule 3).
 */
@Suppress("TooManyFunctions") // One channel's request, subscription and frame plumbing: splitting it hides the order.
internal class EncryptedSession(
    private val socket: ChannelSocket,
    private val codec: FrameCodec,
    private val pairing: Boolean,
    private val scope: CoroutineScope,
    private val onReceived: () -> Unit = {},
    private val trace: AttemptTrace = AttemptTrace.NONE,
) {
    /** Why this session ended; completes once. */
    val ended = CompletableDeferred<Throwable>()

    private val writer = Mutex()
    private val ids = Any()
    private var lastId = 0L
    private var paired = false

    @Volatile private var helloId: Long? = null
    private val calls = ConcurrentHashMap<Long, CompletableDeferred<JsonElement>>()
    private val streams = ConcurrentHashMap<Long, Channel<Event>>()
    private val reader: Job = scope.launch { read() }

    /** A subscription's [events]: closed normally at the host's `end`, with the error otherwise. */
    class Subscription(
        val id: Long,
        val events: ReceiveChannel<Event>,
    )

    class Event(val body: JsonObject, val plaintextBytes: Int)

    /** Calls [method] and returns its `ok`; an [RpcError] for its `err`. */
    suspend fun call(
        method: String,
        body: JsonElement,
        timeoutMillis: Long,
    ): JsonElement {
        synchronized(ids) {
            check(if (pairing) method == PAIR && !paired else method in NORMAL_CALLS) { "Not allowed here: $method" }
            if (pairing) paired = true
        }
        val id = nextId()
        val result = CompletableDeferred<JsonElement>()
        calls[id] = result
        if (method == "hello") {
            helloId = id
            trace.mark(AttemptTrace.Phase.HELLO_QUEUED)
        }
        try {
            failIfEnded()
            send(
                buildJsonObject {
                    put("id", id)
                    put("m", method)
                    put("b", body)
                },
            )
            if (method == "hello") trace.mark(AttemptTrace.Phase.HELLO_WRITTEN)
            return deadline(timeoutMillis, method) { result.await() }
        } finally {
            helloId = null
            // An answer that never came: tell the host to drop it. Never on a pairing channel, which takes only `pair`.
            if (calls.remove(id) != null && !pairing) cancelRemote(id)
        }
    }

    /** Subscribes to `events` from [since] as an Android client (remote-relay section 6.5). */
    suspend fun subscribeEvents(since: Long): Subscription {
        check(!pairing) { "A pairing channel takes only pair" }
        val id = nextId()
        val events = Channel<Event>(EVENT_BUFFER)
        streams[id] = events
        failIfEnded()
        send(
            buildJsonObject {
                put("id", id)
                put("sub", "events")
                put(
                    "b",
                    buildJsonObject {
                        put("since", since)
                        put("client", "android")
                    },
                )
            },
        )
        trace.mark(AttemptTrace.Phase.SUBSCRIBE_SENT)
        return Subscription(id, events)
    }

    /** Stops [subscription] here and asks the host to end it, before anything sent after this. */
    suspend fun unsubscribe(subscription: Subscription) {
        streams.remove(subscription.id)?.cancel()
        send(
            buildJsonObject {
                put("id", subscription.id)
                put("cancel", true)
            },
        )
    }

    /** Ends the session and closes its socket. */
    fun close() {
        fail(IOException("Session closed"))
        reader.cancel()
    }

    private fun nextId(): Long =
        synchronized(ids) {
            // u32 ids, never reused within a connection: a fresh connection before they would wrap.
            if (lastId >= MAX_ID) throw ProtocolException(ProtocolException.Kind.RekeyNeeded, "Request ids ran out")
            ++lastId
        }

    private fun failIfEnded() {
        if (ended.isCompleted) {
            @Suppress("OPT_IN_USAGE")
            throw ended.getCompleted() as? IOException ?: IOException("Session ended")
        }
    }

    @Suppress("TooGenericExceptionCaught") // Any failure while sending ends the session: counters may be spent.
    private suspend fun send(message: JsonObject) {
        writer.withLock {
            failIfEnded()
            try {
                for (frame in codec.seal(message.toString().toByteArray())) socket.send(frame.toJson().toString())
            } catch (error: CancellationException) {
                // A frame may be half sent: this session's counters can't be trusted any more.
                fail(IOException("Send cancelled"))
                throw error
            } catch (error: Exception) {
                fail(error)
                throw error
            }
        }
    }

    @Suppress("TooGenericExceptionCaught") // Best effort: a failed session is reconnected by its owner.
    private fun cancelRemote(id: Long) {
        if (ended.isCompleted) return
        scope.launch {
            try {
                send(
                    buildJsonObject {
                        put("id", id)
                        put("cancel", true)
                    },
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The session failed meanwhile; its owner reconnects.
            }
        }
    }

    @Suppress("TooGenericExceptionCaught") // Whatever stops the reader ends the session with that reason.
    private suspend fun read() {
        try {
            while (true) {
                val received = socket.receive()
                if (helloId != null) trace.mark(AttemptTrace.Phase.HELLO_FIRST_WIRE)
                handleWire(parseObject(received))
            }
        } catch (error: CancellationException) {
            fail(IOException("Session closed"))
            throw error
        } catch (error: Exception) {
            fail(error)
        }
    }

    private suspend fun handleWire(wire: JsonObject) {
        when (wire.text("t")) {
            "f" -> codec.open(Frame.parse(wire))?.let {
                val message = parseObject(it.toString(Charsets.UTF_8))
                handleInner(message, it.size)
            }
            // A plain reject after the handshake comes just before the close that says what it means.
            "reject" -> Unit
            else -> malformed("Unexpected channel message")
        }
    }

    private suspend fun handleInner(message: JsonObject, plaintextBytes: Int) {
        val id = (message["id"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
        if (id == null || id !in 1..MAX_ID) malformed("Bad RPC id")
        traceHelloReply(id, message)
        onReceived()
        when {
            "ev" in message -> {
                val event = message["ev"] as? JsonObject
                    ?: malformed("An event is an object")
                // Waiting here slows the reader instead of dropping catch-up; a cancelled subscription drops it.
                try {
                    streams[id]?.send(Event(event, plaintextBytes))
                } catch (_: ClosedSendChannelException) {
                    // Unsubscribed meanwhile.
                } catch (_: CancellationException) {
                    // A subscription cancelled here closes with a CancellationException; the reader's own goes on.
                    currentCoroutineContext().ensureActive()
                }
            }
            (message["end"] as? JsonPrimitive)?.booleanOrNull == true -> streams.remove(id)?.close()
            "err" in message -> {
                val detail = message["err"] as? JsonObject
                val failure = RpcError(
                    (detail?.get("status") as? JsonPrimitive)?.intOrNull ?: SERVER_ERROR,
                    detail?.text("message"),
                )
                calls.remove(id)?.completeExceptionally(failure)
                streams.remove(id)?.close(failure)
            }
            "ok" in message -> calls.remove(id)?.complete(message.getValue("ok"))
            else -> malformed("Invalid RPC message")
        }
    }

    private fun fail(error: Throwable) {
        if (!ended.complete(error)) return
        for (key in calls.keys) calls.remove(key)?.completeExceptionally(error)
        for (key in streams.keys) streams.remove(key)?.close(error)
        socket.close(closeCode(error))
    }

    private fun traceHelloReply(id: Long, message: JsonObject) {
        if (id == helloId && ("ok" in message || "err" in message)) trace.mark(AttemptTrace.Phase.HELLO_DECRYPTED)
    }

    companion object {
        const val PAIR = "pair"
        val NORMAL_CALLS = setOf("hello")
        const val MAX_ID = 0xffff_ffffL
        const val EVENT_BUFFER = 256
        private const val SERVER_ERROR = 500
        private const val PROTOCOL_ERROR = 4002
        private const val TOO_LARGE = 4013

        /** 4013 for a message over the limit, 4002 for any other protocol error, else a normal close. */
        fun closeCode(error: Throwable): Int =
            when ((error as? ProtocolException)?.kind) {
                null -> ChannelSocket.NORMAL_CLOSE
                ProtocolException.Kind.TooLarge -> TOO_LARGE
                else -> PROTOCOL_ERROR
            }
    }
}

private val json = Json { isLenient = false }

private const val NANOS_PER_MILLI = 1_000_000L

/** A JSON object, else a [ProtocolException.Kind.Malformed] that never repeats the text. */
internal fun parseObject(text: String): JsonObject =
    try {
        json.parseToJsonElement(text) as? JsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } ?: malformed("Not a JSON object")

/** A [ProtocolException.Kind.Malformed]: close `4002`. */
internal fun malformed(message: String): Nothing = throw ProtocolException(ProtocolException.Kind.Malformed, message)

/** A string field, or null. */
internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
