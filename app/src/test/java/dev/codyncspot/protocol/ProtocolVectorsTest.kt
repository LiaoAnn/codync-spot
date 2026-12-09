package dev.codyncspot.protocol

import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every value here is checked against the upstream vectors byte for byte. */
class ProtocolVectorsTest {
    private val keys = Vectors.section("keys")
    private val hs = Vectors.section("handshake")

    @Test fun `signing keys and the computer id match the vectors`() {
        assertArrayEquals(keys.bytes("hostSignPub"), Crypto.signingPublic(keys.bytes("hostSignSeed")))
        assertArrayEquals(keys.bytes("deviceSignPub"), DeviceKey(keys.bytes("deviceSignSeed")).publicKey)
        assertEquals(keys.text("deviceSignPub"), DeviceKey(keys.bytes("deviceSignSeed")).publicKeyBase64)
        assertEquals(keys.text("computerId"), Ids.computerId(keys.bytes("hostSignPub")))
    }

    @Test fun `offer id and pair check code match the vectors`() {
        val pairing = Vectors.section("pairing")
        assertEquals(pairing.text("offerId"), Ids.offerId(pairing.bytes("code")))
        assertEquals(
            Vectors.section("pairCheck").text("code"),
            Ids.pairCheck(keys.bytes("deviceSignPub"), keys.bytes("hostSignPub")),
        )
    }

    @Test fun `BouncyCastle X-Wing is the draft's in both directions`() {
        assertArrayEquals(hs.bytes("deviceEphPub"), XWing.publicKey(hs.bytes("deviceEphSeed")))
        assertArrayEquals(keys.bytes("hostBoxPub"), XWing.publicKey(keys.bytes("hostBoxSeed")))
        assertEquals(XWing.PUBLIC_SIZE, hs.bytes("deviceEphPub").size)
        assertEquals(XWing.CIPHERTEXT_SIZE, hs.bytes("ct").size)
        assertArrayEquals(hs.bytes("sharedSecret"), XWing.decapsulate(hs.bytes("deviceEphSeed"), hs.bytes("ct")))
        val encapsulated = XWing.encapsulate(hs.bytes("deviceEphPub"), fixedRandom(hs.bytes("hostEncapsRandomness")))
        assertArrayEquals(hs.bytes("ct"), encapsulated.ciphertext)
        assertArrayEquals(hs.bytes("sharedSecret"), encapsulated.secret)
    }

    @Test fun `handshake inputs signatures and session keys match the vectors`() {
        val cid = Base64Url.decode(keys.text("computerId"), 16)
        val dk = keys.bytes("deviceSignPub")
        val input = Crypto.hs1Input(cid, dk, hs.bytes("deviceEphPub"), hs.bytes("n"))
        assertArrayEquals(hs.bytes("hs1SignInput"), input)
        assertArrayEquals(hs.bytes("hs1Sig"), Crypto.sign(keys.bytes("deviceSignSeed"), input))
        val transcript = Crypto.transcriptHash(cid, dk, hs.bytes("deviceEphPub"), hs.bytes("n"), hs.bytes("ct"))
        assertArrayEquals(hs.bytes("transcriptHash"), transcript)
        assertArrayEquals(hs.bytes("hs2Sig"), Crypto.sign(keys.bytes("hostSignSeed"), transcript))
        val prk = Crypto.hkdfExtract(transcript, hs.bytes("sharedSecret"))
        assertArrayEquals(hs.bytes("prk"), prk)
        assertArrayEquals(hs.bytes("kD2H"), Crypto.hkdfExpand(prk, "codync/d2h/v2"))
        assertArrayEquals(hs.bytes("kH2D"), Crypto.hkdfExpand(prk, "codync/h2d/v2"))
    }

    @Test fun `Handshake reproduces the vector hello and derives the vector keys from its welcome`() {
        val handshake = Handshake(
            keys.text("computerId"),
            keys.text("hostSignPub"),
            DeviceKey(keys.bytes("deviceSignSeed")),
            ephemeralSeed = hs.bytes("deviceEphSeed"),
            nonce = hs.bytes("n"),
        )
        val hello = handshake.hello(pair = false)
        assertEquals("hello", hello.text("t"))
        assertEquals(2, hello.getValue("v").jsonPrimitive.int)
        assertEquals(keys.text("deviceSignPub"), hello.text("dk"))
        assertEquals(hs.text("deviceEphPub"), hello.text("ek"))
        assertEquals(hs.text("n"), hello.text("n"))
        assertEquals(hs.text("hs1Sig"), hello.text("sig"))
        assertEquals(null, hello["pair"])
        val keysOut = handshake.finish(welcome(hs.text("ct"), hs.text("hs2Sig")))
        assertArrayEquals(hs.bytes("kD2H"), keysOut.d2h)
        assertArrayEquals(hs.bytes("kH2D"), keysOut.h2d)
    }

    @Test fun `a pairing hello says so`() {
        val handshake =
            Handshake(keys.text("computerId"), keys.text("hostSignPub"), DeviceKey(keys.bytes("deviceSignSeed")))
        assertEquals(true, handshake.hello(pair = true).getValue("pair").jsonPrimitive.boolean)
    }

    @Test fun `every vector frame seals byte for byte and opens back`() {
        Vectors.root.getValue("frames").jsonArray.forEach { element ->
            val frame = element.jsonObject
            val key = hs.bytes(if (frame.text("dir") == "d2h") "kD2H" else "kH2D")
            val counter = frame.getValue("c").jsonPrimitive.long
            val final = frame.getValue("final").jsonPrimitive.boolean
            val message = frame.text("message").toByteArray()
            val sealed = FrameCrypto.seal(key, counter, final, message)
            assertArrayEquals(frame.bytes("d"), sealed)
            val opened = FrameCrypto.open(key, counter, sealed)
            assertEquals(final, opened.final)
            assertArrayEquals(message, opened.chunk)
        }
    }

    @Test fun `the device codec opens the host's vector frame`() {
        val frame = Vectors.root.getValue("frames").jsonArray.map { it.jsonObject }.first { it.text("dir") == "h2d" }
        val codec = FrameCodec(SessionKeys(hs.bytes("kD2H"), hs.bytes("kH2D")))
        val wire = buildJsonObject {
            put("t", "f")
            put("c", frame.getValue("c").jsonPrimitive.long)
            put("d", frame.text("d"))
        }
        assertEquals(frame.text("message"), codec.open(Frame.parse(wire))?.toString(Charsets.UTF_8))
    }

    private fun welcome(ct: String, sig: String) = buildJsonObject {
        put("t", "welcome")
        put("v", 2)
        put("ct", ct)
        put("sig", sig)
    }
}
