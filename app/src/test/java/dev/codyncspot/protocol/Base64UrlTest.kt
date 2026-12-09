package dev.codyncspot.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Base64UrlTest {
    @Test fun `bytes round trip without padding in the url alphabet`() {
        val bytes = byteArrayOf(-5, -1, -2, 0, 1)
        assertEquals("-__-AAE", Base64Url.encode(bytes))
        assertArrayEquals(bytes, Base64Url.decode("-__-AAE"))
        for (size in 0..5) assertArrayEquals(
            ByteArray(size) { 9 },
            Base64Url.decode(Base64Url.encode(ByteArray(size) { 9 })),
        )
    }

    @Test fun `padding, the standard alphabet and non canonical text are refused`() {
        for (bad in listOf("AQ==", "+/8", "/w", "AQ=", "A", "AR", "a b", "é")) {
            assertEquals(bad, ProtocolException.Kind.Malformed, protocolKind { Base64Url.decode(bad) })
        }
    }

    @Test fun `a fixed size is enforced`() {
        assertEquals(
            ProtocolException.Kind.Malformed,
            protocolKind { Base64Url.decode(Base64Url.encode(ByteArray(31)), 32) },
        )
        assertEquals(32, Base64Url.decode(Base64Url.encode(ByteArray(32)), 32).size)
    }

    @Test fun `errors do not echo the input`() {
        val secret = "c2VjcmV0LXZhbHVl="
        val error = assertFails<ProtocolException> { Base64Url.decode(secret) }
        assertEquals(false, error.toString().contains(secret))
    }
}
