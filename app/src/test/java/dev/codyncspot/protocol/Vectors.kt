package dev.codyncspot.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bouncycastle.crypto.prng.FixedSecureRandom
import org.junit.Assert.assertThrows

/** Upstream Codync v2.58.3 `docs/reference/fixtures/remote-relay-vectors.json`, copied into test resources by #12. */
internal object Vectors {
    val root: JsonObject by lazy {
        val resource = requireNotNull(Vectors::class.java.getResource("/remote-relay-vectors.json")) {
            "remote-relay-vectors.json is missing from app/src/test/resources"
        }
        Json.parseToJsonElement(resource.readText()).jsonObject
    }

    fun section(name: String): JsonObject = root.getValue(name).jsonObject
}

internal fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

internal fun JsonObject.bytes(key: String): ByteArray = Base64Url.decode(text(key))

internal fun fixedRandom(bytes: ByteArray) = FixedSecureRandom(bytes)

internal inline fun <reified T : Throwable> assertFails(noinline block: () -> Unit): T =
    assertThrows(T::class.java) { block() }

internal fun protocolKind(block: () -> Unit): ProtocolException.Kind = assertFails<ProtocolException>(block).kind
