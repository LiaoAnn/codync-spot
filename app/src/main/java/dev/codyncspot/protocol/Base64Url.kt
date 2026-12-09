// Adapted from Codync v2.58.3 apps/android/core (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: errors are ProtocolException and never echo the input.

package dev.codyncspot.protocol

import java.util.Base64

/** Base64url without padding (RFC 4648 section 5): every binary protocol field (remote-relay section 1). */
object Base64Url {
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()
    private const val INVALID_REMAINDER = 1
    private const val QUANTUM = 4

    fun encode(bytes: ByteArray): String = encoder.encodeToString(bytes)

    /** Decodes canonical base64url only; with [size], exactly that many bytes. Refusals are [ProtocolException]s. */
    fun decode(text: String, size: Int? = null): ByteArray {
        val alphabet = text.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }
        if (!alphabet || text.length % QUANTUM == INVALID_REMAINDER) malformed("Invalid base64url value")
        val bytes = decoder.decode(text)
        if (encode(bytes) != text) malformed("Non-canonical base64url value")
        if (size != null && bytes.size != size) malformed("Base64url value has the wrong length")
        return bytes
    }
}
