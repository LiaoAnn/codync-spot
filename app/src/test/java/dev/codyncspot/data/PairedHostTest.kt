package dev.codyncspot.data

import dev.codyncspot.model.HostId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairedHostTest {
    @Test
    fun toStringKeepsTheAddressesOut() {
        val host =
            PairedHost(
                id = HostId("c-1"),
                name = "測試電腦",
                device = "laptop",
                signKey = "c2lnbg",
                urls = listOf("http://192.0.2.10:19222", "http://test-host.invalid:19222"),
                pairedAtMillis = 5L,
            )
        val text = host.toString()
        assertFalse(text, text.contains("192.0.2.10"))
        assertFalse(text, text.contains("test-host.invalid"))
        assertTrue(text, text.contains("c-1"))
    }
}
