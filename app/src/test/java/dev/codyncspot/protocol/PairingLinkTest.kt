package dev.codyncspot.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.URLEncoder

/** `codync://pair?v=4` links (remote-relay §4.1), the Codync cloud always dropped. Reserved test addresses only. */
class PairingLinkTest {
    private val keys = Vectors.section("keys")
    private val code = Vectors.section("pairing").text("code")
    private val direct = listOf("http://192.0.2.10:7700", "https://host.example.test")
    private val params = linkedMapOf(
        "v" to "4",
        "name" to "Test computer",
        "id" to keys.text("computerId"),
        "sk" to keys.text("hostSignPub"),
        "code" to code,
        "urls" to direct.joinToString(","),
        "cloud" to "https://cloud.example.test",
    )

    private fun link(fields: Map<String, String> = params, scheme: String = "codync://pair") =
        scheme + "?" + fields.entries.joinToString("&") { (key, value) -> "$key=" + URLEncoder.encode(value, "UTF-8") }

    private fun problem(text: String) = assertFails<PairingLinkException> { PairingLink.parse(text) }.problem

    @Test fun `a valid link keeps the pinned key the code and the direct addresses`() {
        val link = PairingLink.parse(" ${link()} \n")
        assertEquals(keys.text("computerId"), link.computerId)
        assertEquals(keys.text("hostSignPub"), link.signKey)
        assertEquals("Test computer", link.name)
        assertEquals(code, link.code)
        assertEquals(direct, link.urls)
        assertEquals(Vectors.section("pairing").text("offerId"), link.offerId)
    }

    @Test fun `the cloud address is dropped`() {
        val link = PairingLink.parse(link())
        assertFalse(link.urls.any { it.contains("cloud") })
        assertFalse(PairingLink::class.java.declaredFields.any { it.name.contains("cloud", ignoreCase = true) })
    }

    @Test fun `a link with only a cloud address and no direct one is refused clearly`() {
        assertEquals(PairingLinkException.Problem.NoDirectAddress, problem(link(params - "urls")))
        assertEquals(PairingLinkException.Problem.NoDirectAddress, problem(link(params + ("urls" to ""))))
    }

    @Test fun `addresses that are not plain http or https are dropped`() {
        val bad = listOf(
            "javascript:alert(1)",
            "http://user:pass@host.example.test",
            "ftp://host.example.test",
            "http://h.example.test/#x",
        ).joinToString(",")
        assertEquals(PairingLinkException.Problem.NoDirectAddress, problem(link(params + ("urls" to bad))))
        val mixed = PairingLink.parse(link(params + ("urls" to "$bad,${direct[0]}")))
        assertEquals(listOf(direct[0]), mixed.urls)
    }

    @Test fun `only the first 16 addresses are kept, each once`() {
        val urls = (1..20).map { "http://192.0.2.$it:7700" }
        assertEquals(urls.take(16), PairingLink.parse(link(params + ("urls" to urls.joinToString(",")))).urls)
        val repeated = listOf(direct[0], direct[0], direct[1])
        assertEquals(direct, PairingLink.parse(link(params + ("urls" to repeated.joinToString(",")))).urls)
    }

    @Test fun `another link version asks to update Codync on the computer`() {
        assertEquals(PairingLinkException.Problem.UpdateHost, problem(link(params + ("v" to "3"))))
        assertEquals(PairingLinkException.Problem.UpdateHost, problem(link(params + ("v" to "5"))))
        assertEquals(PairingLinkException.Problem.UpdateHost, problem(link(params - "v")))
    }

    @Test fun `an id that is not the signing key's computer id is refused`() {
        val other = Base64Url.encode(Crypto.signingPublic(ByteArray(32) { 7 }))
        assertEquals(PairingLinkException.Problem.Damaged, problem(link(params + ("sk" to other))))
        assertEquals(PairingLinkException.Problem.Damaged, problem(link(params + ("id" to "AAAAAAAAAAAAAAAAAAAAAA"))))
    }

    @Test fun `damaged fields are refused`() {
        assertEquals(PairingLinkException.Problem.Damaged, problem(link(params + ("code" to "short"))))
        assertEquals(PairingLinkException.Problem.Damaged, problem(link(params - "code")))
        assertEquals(PairingLinkException.Problem.Damaged, problem(link(params + ("sk" to "invalid"))))
        assertEquals(PairingLinkException.Problem.Damaged, problem(link(params - "id")))
        assertEquals(PairingLinkException.Problem.Damaged, problem(link() + "&sk=" + keys.text("hostSignPub")))
        assertEquals(PairingLinkException.Problem.Damaged, problem(link() + "&x=" + "a".repeat(16 * 1024)))
    }

    @Test fun `text that is not a Codync pairing link is not one`() {
        assertEquals(PairingLinkException.Problem.NotPairingLink, problem("https://example.test/?v=4"))
        assertEquals(PairingLinkException.Problem.NotPairingLink, problem(link(scheme = "codync://other")))
        assertEquals(PairingLinkException.Problem.NotPairingLink, problem(link(scheme = "codync-dev://pair")))
        assertEquals(PairingLinkException.Problem.NotPairingLink, problem("codync://pair"))
        assertEquals(PairingLinkException.Problem.NotPairingLink, problem("not a link at all"))
    }

    @Test fun `a blank name becomes a default one`() {
        assertEquals("My computer", PairingLink.parse(link(params + ("name" to " "))).name)
        assertEquals("My computer", PairingLink.parse(link(params - "name")).name)
    }

    @Test fun `the pair check code is the one the computer shows`() {
        val deviceKey = DeviceKey(keys.bytes("deviceSignSeed"))
        assertEquals(Vectors.section("pairCheck").text("code"), PairingLink.parse(link()).pairCheck(deviceKey))
    }

    @Test fun `a parsed link and its errors never print the code or keys`() {
        val link = PairingLink.parse(link())
        listOf(link.toString(), problemMessage(link(params + ("v" to "3"))), problemMessage(link(params - "urls")))
            .forEach { text ->
                assertFalse(text.contains(code))
                assertFalse(text.contains(keys.text("hostSignPub")))
                assertFalse(text.contains("192.0.2.10"))
            }
    }

    private fun problemMessage(text: String): String =
        assertFails<PairingLinkException> { PairingLink.parse(text) }.let { "${it.message} $it ${it.cause}" }
}
