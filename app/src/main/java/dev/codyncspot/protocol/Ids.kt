// Adapted from Codync v2.58.3 apps/android/core (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: only the ids this app uses.

package dev.codyncspot.protocol

/** Ids derived from keys (remote-relay sections 1 and 4.1). */
object Ids {
    private const val ID_BYTES = 16
    private const val CODE_BYTES = 16
    private const val CHECK_BYTES = 4
    private const val CHECK_MODULUS = 1_000_000L
    private const val CHECK_DIGITS = 6
    private const val BYTE_BITS = 8
    private const val BYTE_MASK = 0xffL

    /** `b64url(SHA-256(hostSignPub)[0..16])`: the computer's stable id, checked against the pairing link's `id`. */
    fun computerId(hostSignKey: ByteArray): String {
        require(hostSignKey.size == Crypto.KEY_SIZE) { "A host signing key is 32 bytes" }
        return Base64Url.encode(Crypto.sha256(hostSignKey).copyOf(ID_BYTES))
    }

    /** `b64url(SHA-256("codync/offer/v1" ‖ code)[0..16])`: names a pairing offer on the relay. */
    fun offerId(code: ByteArray): String {
        require(code.size == CODE_BYTES) { "A pairing code is 16 bytes" }
        return Base64Url.encode(Crypto.sha256("codync/offer/v1".toByteArray(), code).copyOf(ID_BYTES))
    }

    /**
     * The six digits both screens show while the computer asks whether to let this device in:
     * the first four bytes of `SHA-256("codync/pair-check/v1" ‖ dk ‖ hostSignKey)`, big-endian, modulo a million.
     */
    fun pairCheck(deviceKey: ByteArray, hostSignKey: ByteArray): String {
        require(deviceKey.size == Crypto.KEY_SIZE && hostSignKey.size == Crypto.KEY_SIZE) { "Keys are 32 bytes" }
        val hash = Crypto.sha256("codync/pair-check/v1".toByteArray(), deviceKey, hostSignKey)
        val number = hash.take(CHECK_BYTES).fold(0L) { value, byte ->
            (value shl BYTE_BITS) or (byte.toLong() and BYTE_MASK)
        }
        return (number % CHECK_MODULUS).toString().padStart(CHECK_DIGITS, '0')
    }
}
