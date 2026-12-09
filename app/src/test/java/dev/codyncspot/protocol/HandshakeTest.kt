package dev.codyncspot.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Counter-examples for the device side of handshake v2 (remote-relay §6.2). */
class HandshakeTest {
    private val keys = Vectors.section("keys")
    private val hs = Vectors.section("handshake")
    private val deviceKey = DeviceKey(keys.bytes("deviceSignSeed"))

    private fun handshake(signKey: String = keys.text("hostSignPub")) = Handshake(
        keys.text("computerId"),
        signKey,
        deviceKey,
        ephemeralSeed = hs.bytes("deviceEphSeed"),
        nonce = hs.bytes("n"),
    )

    private fun welcome(
        ct: ByteArray = hs.bytes("ct"),
        sig: ByteArray = hs.bytes("hs2Sig"),
        v: Int = 2,
        t: String = "welcome",
    ): JsonObject = buildJsonObject {
        put("t", t)
        put("v", v)
        put("ct", Base64Url.encode(ct))
        put("sig", Base64Url.encode(sig))
    }

    @Test fun `hello always carries a 1216 byte X-Wing key and a 32 byte nonce`() {
        val hello = Handshake(keys.text("computerId"), keys.text("hostSignPub"), deviceKey).hello(pair = false)
        assertEquals(XWing.PUBLIC_SIZE, Base64Url.decode(hello.text("ek")).size)
        assertEquals(32, Base64Url.decode(hello.text("n")).size)
        assertEquals(64, Base64Url.decode(hello.text("sig")).size)
    }

    @Test fun `two handshakes never share an ephemeral key or nonce`() {
        val one = Handshake(keys.text("computerId"), keys.text("hostSignPub"), deviceKey).hello(pair = false)
        val two = Handshake(keys.text("computerId"), keys.text("hostSignPub"), deviceKey).hello(pair = false)
        assertFalse(one.text("ek") == two.text("ek"))
        assertFalse(one.text("n") == two.text("n"))
    }

    @Test fun `a welcome ciphertext of the wrong length is a protocol error before the signature check`() {
        val ct = hs.bytes("ct")
        for (bad in listOf(ct.copyOf(XWing.CIPHERTEXT_SIZE - 1), ct.copyOf(XWing.CIPHERTEXT_SIZE + 1), ByteArray(0))) {
            // A wrong signature too: the length must be what fails, not the signature.
            assertEquals(
                ProtocolException.Kind.Malformed,
                protocolKind { handshake().finish(welcome(ct = bad, sig = ByteArray(64))) },
            )
        }
    }

    @Test fun `an X-Wing public key or ciphertext of the wrong length is a protocol error`() {
        val ek = hs.bytes("deviceEphPub")
        assertEquals(ProtocolException.Kind.Malformed, protocolKind { XWing.encapsulate(ek.copyOf(ek.size - 1)) })
        assertEquals(ProtocolException.Kind.Malformed, protocolKind { XWing.encapsulate(ek.copyOf(ek.size + 1)) })
        assertEquals(
            ProtocolException.Kind.Malformed,
            protocolKind { XWing.decapsulate(hs.bytes("deviceEphSeed"), hs.bytes("ct").copyOf(100)) },
        )
        assertEquals(ProtocolException.Kind.Malformed, protocolKind { XWing.publicKey(ByteArray(31)) })
    }

    @Test fun `a welcome signed by another host key means the host identity changed`() {
        val other = ByteArray(32) { 7 }
        val cid = Base64Url.decode(keys.text("computerId"), 16)
        val transcript = Crypto.transcriptHash(
            cid,
            keys.bytes("deviceSignPub"),
            hs.bytes("deviceEphPub"),
            hs.bytes("n"),
            hs.bytes("ct"),
        )
        val forged = Crypto.sign(other, transcript)
        assertEquals(ProtocolException.Kind.IdentityChanged, protocolKind { handshake().finish(welcome(sig = forged)) })
    }

    @Test fun `a welcome signature over another transcript is refused`() {
        val sig = hs.bytes("hs2Sig").also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertEquals(ProtocolException.Kind.IdentityChanged, protocolKind { handshake().finish(welcome(sig = sig)) })
    }

    @Test fun `a signature of the wrong length is a protocol error`() {
        assertEquals(
            ProtocolException.Kind.Malformed,
            protocolKind { handshake().finish(welcome(sig = hs.bytes("hs2Sig").copyOf(63))) },
        )
    }

    @Test fun `a welcome of another version or type is a protocol error`() {
        assertEquals(ProtocolException.Kind.Malformed, protocolKind { handshake().finish(welcome(v = 1)) })
        assertEquals(ProtocolException.Kind.Malformed, protocolKind { handshake().finish(welcome(t = "reject")) })
        val noCt = buildJsonObject {
            put("t", "welcome")
            put("v", 2)
            put("sig", hs.text("hs2Sig"))
        }
        assertEquals(ProtocolException.Kind.Malformed, protocolKind { handshake().finish(noCt) })
    }

    @Test fun `a pinned key that does not match the computer id is refused`() {
        val otherKey = Base64Url.encode(Crypto.signingPublic(ByteArray(32) { 7 }))
        assertEquals(ProtocolException.Kind.Malformed, protocolKind { handshake(signKey = otherKey) })
    }

    @Test fun `a handshake finishes only once`() {
        val handshake = handshake()
        handshake.finish(welcome())
        assertFails<IllegalStateException> { handshake.finish(welcome()) }
    }

    @Test fun `session keys and device keys never print their bytes`() {
        val session = handshake().finish(welcome())
        assertFalse(session.toString().contains(hs.text("kD2H")))
        assertFalse(session.toString().contains(hs.text("kH2D")))
        assertFalse(deviceKey.toString().contains(keys.text("deviceSignSeed")))
        assertFalse(deviceKey.toString().contains(keys.text("deviceSignPub")))
    }

    @Test fun `a device key is 32 bytes and round trips its seed`() {
        assertEquals(keys.text("deviceSignSeed"), Base64Url.encode(deviceKey.seed()))
        assertFails<IllegalArgumentException> { DeviceKey(ByteArray(31)) }
        val generated = DeviceKey.generate()
        assertEquals(32, generated.publicKey.size)
        assertEquals(generated.publicKeyBase64, DeviceKey(generated.seed()).publicKeyBase64)
    }
}
