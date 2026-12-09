package dev.codyncspot.storage

/** Wraps only the device seed; production keeps the wrapping key in AndroidKeyStore. */
internal interface SeedWrapper {
    fun wrap(seed: ByteArray): ByteArray
    fun unwrap(wrapped: ByteArray): ByteArray
    fun deleteKey()
}
