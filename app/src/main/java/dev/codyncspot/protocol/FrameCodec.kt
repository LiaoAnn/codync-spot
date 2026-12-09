// Adapted from Codync v2.58.3 apps/android/core Frames.kt and RelayCrypto.kt (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: one codec for both directions of a connection, wire JSON parsing, a codec that stays
// closed after a bad frame, and errors as ProtocolException kinds.

package dev.codyncspot.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/** One encrypted `f` message: [counter] and [data] (ciphertext and 16-byte tag). */
class Frame(val counter: Long, val data: ByteArray) {
    /** `{"t":"f","c":N,"d":"<b64url>"}`. */
    fun toJson(): JsonObject = buildJsonObject {
        put("t", "f")
        put("c", counter)
        put("d", Base64Url.encode(data))
    }

    companion object {
        /** Reads an `f` message; anything else is [ProtocolException.Kind.Malformed]. */
        fun parse(json: JsonObject): Frame {
            if (json.string("t") != "f") malformed("Not a frame")
            val counter = (json["c"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
                ?.takeIf { it >= 0 } ?: malformed("Frame counter is missing or invalid")
            val data = Base64Url.decode(json.string("d") ?: malformed("Frame data is missing"))
            return Frame(counter, data)
        }
    }
}

/**
 * Encrypts what this device sends and decrypts what it receives on one connection (remote-relay section 6.3):
 * ChaCha20-Poly1305 with `d2h` out and `h2d` in, counters from 0 in each direction, 256 KiB chunks.
 * After any [ProtocolException] from [open] the codec stays closed: the caller closes the connection.
 */
class FrameCodec internal constructor(
    private val sendKey: ByteArray,
    private val receiveKey: ByteArray,
    private val maxOutbound: Int = MAX_OUTBOUND,
    private val maxInbound: Int = MAX_INBOUND,
    sendCounter: Long = 0,
) {
    constructor(keys: SessionKeys) : this(keys.d2h, keys.h2d)

    private var sendCounter = sendCounter
    private var receiveCounter = 0L
    private var failed = false
    private val buffer = ByteArrayOutputStream()

    /** Splits a UTF-8 inner message into frames to send in order. Over [MAX_OUTBOUND] is refused. */
    @Synchronized
    fun seal(message: ByteArray): List<Frame> {
        check(!failed) { "This connection already failed; reconnect" }
        require(message.size <= maxOutbound) { "Message is too large" }
        val count = maxOf(1, (message.size + CHUNK_SIZE - 1) / CHUNK_SIZE)
        if (sendCounter + count > FrameCrypto.MAX_COUNTER) {
            protocolError(ProtocolException.Kind.RekeyNeeded, "Channel must be rekeyed")
        }
        return List(count) { index ->
            val from = index * CHUNK_SIZE
            val chunk = message.copyOfRange(from, minOf(from + CHUNK_SIZE, message.size))
            Frame(sendCounter, FrameCrypto.seal(sendKey, sendCounter, index == count - 1, chunk)).also { sendCounter++ }
        }
    }

    /** Opens the next frame; returns the whole inner message after its last chunk, else null. */
    @Synchronized
    fun open(frame: Frame): ByteArray? {
        check(!failed) { "This connection already failed; reconnect" }
        val final = try {
            accept(frame)
        } catch (error: ProtocolException) {
            failed = true
            buffer.reset()
            throw error
        }
        return if (final) buffer.toByteArray().also { buffer.reset() } else null
    }

    /** Decrypts [frame] into the buffer; true if it was the message's last chunk. */
    private fun accept(frame: Frame): Boolean {
        if (frame.counter != receiveCounter) {
            protocolError(ProtocolException.Kind.OutOfOrder, "Encrypted frame is out of order")
        }
        val opened = FrameCrypto.open(receiveKey, receiveCounter, frame.data)
        if (buffer.size() + opened.chunk.size > maxInbound) {
            protocolError(ProtocolException.Kind.TooLarge, "Message is too large")
        }
        receiveCounter++
        buffer.write(opened.chunk)
        return opened.final
    }

    companion object {
        /** Each frame carries at most this much of a message. */
        const val CHUNK_SIZE = 256 * 1024

        /** What this device sends at most in one message (the pairing channel's limit; requests are small). */
        const val MAX_OUTBOUND = 1024 * 1024

        /** The host-to-device reassembly limit. */
        const val MAX_INBOUND = 16 * 1024 * 1024
    }
}

/** One frame's AEAD (remote-relay section 6.3): nonce `0⁴ ‖ u64be(c)`, aad `"codync/frame/v1" ‖ u64be(c)`. */
internal object FrameCrypto {
    const val MAX_COUNTER = 1L shl 32
    private const val NONCE_PAD = 4
    private const val TAG_SIZE = 16
    private const val LAST: Byte = 0
    private const val MORE: Byte = 1

    class Opened(val final: Boolean, val chunk: ByteArray)

    fun seal(key: ByteArray, counter: Long, final: Boolean, chunk: ByteArray): ByteArray {
        require(counter in 0 until MAX_COUNTER && chunk.size <= FrameCodec.CHUNK_SIZE)
        return Crypto.chacha(true, key, nonce(counter), aad(counter), byteArrayOf(if (final) LAST else MORE) + chunk)
    }

    fun open(key: ByteArray, counter: Long, data: ByteArray): Opened {
        if (counter !in 0 until MAX_COUNTER || data.size !in TAG_SIZE + 1..FrameCodec.CHUNK_SIZE + TAG_SIZE + 1) {
            malformed("Malformed encrypted frame")
        }
        val plain = Crypto.chacha(false, key, nonce(counter), aad(counter), data)
        if (plain[0] != LAST && plain[0] != MORE) malformed("Invalid chunk flag")
        return Opened(plain[0] == LAST, plain.copyOfRange(1, plain.size))
    }

    private fun bigEndian(counter: Long): ByteArray = ByteBuffer.allocate(Long.SIZE_BYTES).putLong(counter).array()

    private fun nonce(counter: Long) = ByteArray(NONCE_PAD) + bigEndian(counter)

    private fun aad(counter: Long) = "codync/frame/v1".toByteArray() + bigEndian(counter)
}
