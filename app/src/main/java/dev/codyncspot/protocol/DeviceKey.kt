// Adapted from Codync v2.58.3 apps/android/core DeviceIdentity.kt (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: the Ed25519 device key only (no push key), and it never prints itself.

package dev.codyncspot.protocol

import java.security.SecureRandom

/**
 * This device's Ed25519 identity (remote-relay section 3.2), from a 32-byte seed. The credential store (#15) keeps
 * [seed]; nothing else serializes or logs it, and [toString] is redacted.
 */
class DeviceKey(seed: ByteArray) {
    private val seed: ByteArray

    init {
        require(seed.size == Crypto.KEY_SIZE) { "A device key seed is 32 bytes" }
        this.seed = seed.copyOf()
    }

    private val public: ByteArray = Crypto.signingPublic(this.seed)

    /** The 32-byte public key (`dk`). */
    val publicKey: ByteArray get() = public.copyOf()

    /** [publicKey] in base64url, as `hello.dk` carries it. */
    val publicKeyBase64: String = Base64Url.encode(public)

    /** A copy of the private seed, for the credential store only. */
    fun seed(): ByteArray = seed.copyOf()

    internal fun sign(input: ByteArray): ByteArray = Crypto.sign(seed, input)

    override fun toString(): String = "DeviceKey(<redacted>)"

    companion object {
        fun generate(random: SecureRandom = SecureRandom()): DeviceKey =
            DeviceKey(ByteArray(Crypto.KEY_SIZE).also(random::nextBytes))
    }
}
