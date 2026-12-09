package dev.codyncspot.protocol

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Frame encryption, ordering, chunking and limits (remote-relay §6.3). */
class FrameCodecTest {
    private val hs = Vectors.section("handshake")
    private val d2h = hs.bytes("kD2H")
    private val h2d = hs.bytes("kH2D")

    private fun device(maxInbound: Int = FrameCodec.MAX_INBOUND) =
        FrameCodec(d2h, h2d, maxOutbound = FrameCodec.MAX_OUTBOUND, maxInbound = maxInbound)

    /** The host's side of the same channel: it seals with h2d and opens with d2h. */
    private fun host(maxOutbound: Int = FrameCodec.MAX_INBOUND) =
        FrameCodec(h2d, d2h, maxOutbound = maxOutbound, maxInbound = FrameCodec.MAX_INBOUND)

    private fun message(size: Int) = ByteArray(size) { (it % 251).toByte() }

    @Test fun `the public codec uses d2h to send and h2d to receive`() {
        val codec = FrameCodec(SessionKeys(d2h, h2d))
        val sent = codec.seal("{\"id\":1}".toByteArray())
        assertEquals("{\"id\":1}", host().open(sent.single())?.toString(Charsets.UTF_8))
        val reply = host().seal("{\"id\":1,\"ok\":{}}".toByteArray()).single()
        assertEquals("{\"id\":1,\"ok\":{}}", codec.open(reply)?.toString(Charsets.UTF_8))
    }

    @Test fun `messages round trip in both directions with consecutive counters`() {
        val device = device()
        val host = host()
        repeat(3) { index ->
            val frames = device.seal("request $index".toByteArray())
            assertEquals(listOf(index.toLong()), frames.map { it.counter })
            assertEquals("request $index", host.open(frames.single())?.toString(Charsets.UTF_8))
            val back = host.seal("reply $index".toByteArray()).single()
            assertEquals("reply $index", device.open(back)?.toString(Charsets.UTF_8))
        }
    }

    @Test fun `a skipped counter is refused`() {
        val frames = host().let { host -> List(3) { host.seal("m$it".toByteArray()).single() } }
        val device = device()
        device.open(frames[0])
        assertEquals(ProtocolException.Kind.OutOfOrder, protocolKind { device.open(frames[2]) })
    }

    @Test fun `a repeated frame is refused`() {
        val frame = host().seal("once".toByteArray()).single()
        val device = device()
        device.open(frame)
        assertEquals(ProtocolException.Kind.OutOfOrder, protocolKind { device.open(frame) })
    }

    @Test fun `a frame with a wrong tag or ciphertext fails authentication`() {
        val frame = host().seal("hello".toByteArray()).single()
        val badTag = frame.data.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertEquals(ProtocolException.Kind.Authentication, protocolKind { device().open(Frame(0, badTag)) })
        val badBody = frame.data.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertEquals(ProtocolException.Kind.Authentication, protocolKind { device().open(Frame(0, badBody)) })
    }

    @Test fun `a frame sealed for the other direction fails authentication`() {
        val own = device().seal("loop".toByteArray()).single()
        assertEquals(ProtocolException.Kind.Authentication, protocolKind { device().open(own) })
    }

    @Test fun `a frame shorter than a tag is a protocol error`() {
        assertEquals(ProtocolException.Kind.Malformed, protocolKind { device().open(Frame(0, ByteArray(16))) })
    }

    @Test fun `a long message is split into 256 KiB chunks and reassembled`() {
        val big = message(2 * FrameCodec.CHUNK_SIZE + 88 * 1024)
        val frames = host().seal(big)
        assertEquals(listOf(0L, 1L, 2L), frames.map { it.counter })
        val flags = frames.map { FrameCrypto.open(h2d, it.counter, it.data).final }
        assertEquals(listOf(false, false, true), flags)
        val sizes = frames.map { FrameCrypto.open(h2d, it.counter, it.data).chunk.size }
        assertEquals(listOf(FrameCodec.CHUNK_SIZE, FrameCodec.CHUNK_SIZE, 88 * 1024), sizes)
        val device = device()
        assertNull(device.open(frames[0]))
        assertNull(device.open(frames[1]))
        assertArrayEquals(big, device.open(frames[2]))
    }

    @Test fun `a message of exactly one chunk is one frame and an empty message is still sent`() {
        assertEquals(1, host().seal(message(FrameCodec.CHUNK_SIZE)).size)
        val empty = host().seal(ByteArray(0))
        assertEquals(1, empty.size)
        assertArrayEquals(ByteArray(0), device().open(empty.single()))
    }

    @Test fun `reassembly beyond the inbound limit is too large`() {
        val limit = FrameCodec.CHUNK_SIZE + 10
        val frames = host().seal(message(2 * FrameCodec.CHUNK_SIZE))
        val device = device(maxInbound = limit)
        assertNull(device.open(frames[0]))
        assertEquals(ProtocolException.Kind.TooLarge, protocolKind { device.open(frames[1]) })
    }

    @Test fun `the limits are the protocol's`() {
        assertEquals(256 * 1024, FrameCodec.CHUNK_SIZE)
        assertEquals(16 * 1024 * 1024, FrameCodec.MAX_INBOUND)
        assertEquals(1024 * 1024, FrameCodec.MAX_OUTBOUND)
    }

    @Test fun `the host to device limit of 16 MiB is accepted in full`() {
        val big = message(FrameCodec.MAX_INBOUND)
        val device = device()
        val frames = host().seal(big)
        frames.dropLast(1).forEach { assertNull(device.open(it)) }
        assertEquals(big.size, device.open(frames.last())?.size)
    }

    @Test fun `the device refuses to send more than its outbound limit`() {
        assertFails<IllegalArgumentException> { device().seal(message(FrameCodec.MAX_OUTBOUND + 1)) }
    }

    @Test fun `a channel whose counter would pass 2^32 must be rekeyed`() {
        val codec = FrameCodec(d2h, h2d, FrameCodec.MAX_OUTBOUND, FrameCodec.MAX_INBOUND, sendCounter = (1L shl 32) - 1)
        assertEquals((1L shl 32) - 1, codec.seal(ByteArray(1)).single().counter)
        assertEquals(ProtocolException.Kind.RekeyNeeded, protocolKind { codec.seal(ByteArray(1)) })
    }

    @Test fun `after a bad frame the codec stays closed`() {
        val frames = host().let { host -> List(2) { host.seal("m$it".toByteArray()).single() } }
        val device = device()
        assertEquals(ProtocolException.Kind.OutOfOrder, protocolKind { device.open(frames[1]) })
        assertFails<IllegalStateException> { device.open(frames[0]) }
        assertFails<IllegalStateException> { device.seal(ByteArray(1)) }
    }

    @Test fun `frames go on the wire as t f with c and d`() {
        val frame = host().seal("x".toByteArray()).single()
        val json = frame.toJson()
        assertEquals("f", json.text("t"))
        assertEquals("0", json.text("c"))
        assertArrayEquals(frame.data, Base64Url.decode(json.text("d")))
        val parsed = Frame.parse(json)
        assertEquals(frame.counter, parsed.counter)
        assertArrayEquals(frame.data, parsed.data)
    }

    @Test fun `malformed wire frames are protocol errors`() {
        val d = Base64Url.encode(ByteArray(20))
        val cases = listOf(
            buildJsonObject {
                put("t", "f")
                put("d", d)
            },
            buildJsonObject {
                put("t", "f")
                put("c", 0)
            },
            buildJsonObject {
                put("t", "f")
                put("c", -1)
                put("d", d)
            },
            buildJsonObject {
                put("t", "f")
                put("c", "zero")
                put("d", d)
            },
            buildJsonObject {
                put("t", "f")
                put("c", 0)
                put("d", "not base64!")
            },
            buildJsonObject {
                put("t", "welcome")
                put("c", 0)
                put("d", d)
            },
            buildJsonObject {
                put("t", "f")
                put("c", JsonPrimitive(1.5))
                put("d", d)
            },
        )
        cases.forEach {
            assertEquals(
                it.toString(),
                ProtocolException.Kind.Malformed,
                protocolKind { Frame.parse(it) },
            )
        }
    }
}
