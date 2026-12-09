// Adapted from Codync v2.58.3 apps/android/core Handshake.kt and RelayCrypto.kt (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: takes the pinned computer id and key directly, parses the welcome itself, finishes once
// and wipes its ephemeral seed; errors are ProtocolException kinds.

package dev.codyncspot.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.security.SecureRandom

/** The two directions' 32-byte ChaCha20-Poly1305 keys of one connection. Never printed; dropped with the connection. */
class SessionKeys internal constructor(d2h: ByteArray, h2d: ByteArray) {
    internal val d2h: ByteArray = d2h.copyOf()
    internal val h2d: ByteArray = h2d.copyOf()

    override fun toString(): String = "SessionKeys(<redacted>)"
}

/**
 * The device side of handshake v2 (remote-relay section 6.2), one per connection: send [hello], then pass the host's
 * `welcome` to [finish] for the [SessionKeys]. A fresh X-Wing key and nonce every time.
 *
 * [computerId] and [hostSignKey] are what pairing pinned (`PairingLink.computerId`/`signKey`); they must match.
 */
class Handshake internal constructor(
    computerId: String,
    hostSignKey: String,
    private val deviceKey: DeviceKey,
    ephemeralSeed: ByteArray,
    nonce: ByteArray,
) {
    constructor(
        computerId: String,
        hostSignKey: String,
        deviceKey: DeviceKey,
        random: SecureRandom = SecureRandom(),
    ) : this(computerId, hostSignKey, deviceKey, random.bytes(XWing.SEED_SIZE), random.bytes(NONCE_SIZE))

    private val hostKey = Base64Url.decode(hostSignKey, Crypto.KEY_SIZE)
    private val cid = Base64Url.decode(computerId, COMPUTER_ID_SIZE)
    private val ephemeralSeed = ephemeralSeed.copyOf()
    private val nonce = nonce.copyOf()
    private val ekD: ByteArray
    private var finished = false

    init {
        if (Ids.computerId(hostKey) != computerId) malformed("The pinned key is not this computer's")
        if (this.nonce.size != NONCE_SIZE) malformed("A hello nonce is 32 bytes")
        ekD = XWing.publicKey(this.ephemeralSeed)
    }

    /** `{"t":"hello","v":2,"dk","ek","n","sig"}`, with `"pair":true` on a pairing connection. */
    fun hello(pair: Boolean): JsonObject = buildJsonObject {
        put("t", "hello")
        put("v", VERSION)
        put("dk", deviceKey.publicKeyBase64)
        put("ek", Base64Url.encode(ekD))
        put("n", Base64Url.encode(nonce))
        put("sig", Base64Url.encode(deviceKey.sign(Crypto.hs1Input(cid, deviceKey.publicKey, ekD, nonce))))
        if (pair) put("pair", true)
    }

    /**
     * Checks the host's `welcome` and derives the keys. Type, version and lengths (`ct` 1120, `sig` 64 bytes) are
     * checked before the signature ([ProtocolException.Kind.Malformed]); a signature not by the pinned key is
     * [ProtocolException.Kind.IdentityChanged]. Call once.
     */
    fun finish(welcome: JsonObject): SessionKeys {
        check(!finished) { "A handshake finishes once" }
        finished = true
        try {
            if (welcome.string("t") != "welcome") malformed("Not a welcome")
            if ((welcome["v"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull != VERSION) {
                malformed("Unsupported welcome version")
            }
            val ct = Base64Url.decode(welcome.string("ct") ?: malformed("welcome.ct is missing"), XWing.CIPHERTEXT_SIZE)
            val sig = Base64Url.decode(
                welcome.string("sig") ?: malformed("welcome.sig is missing"),
                Crypto.SIGNATURE_SIZE,
            )
            val transcript = Crypto.transcriptHash(cid, deviceKey.publicKey, ekD, nonce, ct)
            if (!Crypto.verify(hostKey, transcript, sig)) {
                throw ProtocolException(
                    ProtocolException.Kind.IdentityChanged,
                    "This computer's identity changed. Pair it again.",
                )
            }
            val prk = Crypto.hkdfExtract(transcript, XWing.decapsulate(ephemeralSeed, ct))
            return SessionKeys(Crypto.hkdfExpand(prk, "codync/d2h/v2"), Crypto.hkdfExpand(prk, "codync/h2d/v2"))
        } finally {
            ephemeralSeed.fill(0)
        }
    }

    companion object {
        /** The only channel version: no classical hello, no fallback. */
        const val VERSION = 2
        private const val NONCE_SIZE = 32
        private const val COMPUTER_ID_SIZE = 16

        private fun SecureRandom.bytes(size: Int) = ByteArray(size).also(::nextBytes)
    }
}

/** A string field, or null if it is missing or not a string. */
internal fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
