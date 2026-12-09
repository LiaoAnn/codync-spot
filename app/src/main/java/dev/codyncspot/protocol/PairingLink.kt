// Adapted from Codync v2.58.3 apps/android/core Pairing.kt and Computer.kt (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: the Codync cloud address is always dropped, so a link needs a direct address; errors carry
// no input text.

package dev.codyncspot.protocol

import java.net.URI
import java.net.URLDecoder

/**
 * A parsed `codync://pair?v=4&…` link (remote-relay section 4.1). Short-lived: keep only [computerId], [name],
 * [signKey] and [urls] after pairing, never [code] or the link text. [toString] is redacted.
 *
 * There is no cloud field: this app never uses the Codync cloud, so the link's `cloud` is read and dropped.
 */
class PairingLink private constructor(
    /** `b64url(SHA-256(signKey)[0..16])`, checked. */
    val computerId: String,
    /** The computer's display name, or "My computer". */
    val name: String,
    /** The host's Ed25519 public key (base64url), pinned for every later handshake. */
    val signKey: String,
    /** Direct http/https addresses, best first, at most [MAX_URLS], never empty. */
    val urls: List<String>,
    /** The one-time pairing code (base64url, 16 bytes) for the `pair` request. */
    val code: String,
) {
    /** Names this offer on the relay; a direct connection doesn't need it. */
    val offerId: String get() = Ids.offerId(Base64Url.decode(code, CODE_BYTES))

    /** The six digits the computer shows when it asks whether to let [deviceKey]'s device in. */
    fun pairCheck(deviceKey: DeviceKey): String = Ids.pairCheck(deviceKey.publicKey, Base64Url.decode(signKey))

    override fun toString(): String = "PairingLink(<redacted>, urls=${urls.size})"

    companion object {
        /** Devices keep at most this many direct addresses (remote-relay section 4.1). */
        const val MAX_URLS = 16
        private const val VERSION = "4"
        private const val SCHEME = "codync"
        private const val HOST = "pair"
        private const val MAX_LENGTH = 16 * 1024
        private const val CODE_BYTES = 16
        private const val DEFAULT_NAME = "My computer"
        private val DIRECT_SCHEMES = setOf("http", "https")

        /** Parses pasted link text. Refusals are [PairingLinkException]s whose messages hold no input. */
        fun parse(text: String): PairingLink {
            val trimmed = text.trim()
            if (trimmed.length > MAX_LENGTH) fail(PairingLinkException.Problem.Damaged)
            val query = pairingQuery(trimmed) ?: fail(PairingLinkException.Problem.NotPairingLink)
            val fields = fields(query) ?: fail(PairingLinkException.Problem.Damaged)
            if (fields["v"] != VERSION) fail(PairingLinkException.Problem.UpdateHost)
            val signKey = fields["sk"]?.let(::decodeOrNull)?.takeIf { it.size == Crypto.KEY_SIZE }
                ?: fail(PairingLinkException.Problem.Damaged)
            val code = fields["code"]?.takeIf { decodeOrNull(it)?.size == CODE_BYTES }
                ?: fail(PairingLinkException.Problem.Damaged)
            val id = fields["id"]?.takeIf { it == Ids.computerId(signKey) }
                ?: fail(PairingLinkException.Problem.Damaged)
            // `cloud` is never read: the Spot connects only directly (no Codync cloud).
            val urls = directUrls(fields["urls"].orEmpty().split(','))
            if (urls.isEmpty()) fail(PairingLinkException.Problem.NoDirectAddress)
            val name = fields["name"]?.takeIf(String::isNotBlank) ?: DEFAULT_NAME
            return PairingLink(id, name, Base64Url.encode(signKey), urls, code)
        }

        private fun fail(problem: PairingLinkException.Problem): Nothing = throw PairingLinkException(problem)

        private fun pairingQuery(text: String): String? {
            val uri = runCatching { URI(text) }.getOrNull()
            return uri?.takeIf { it.scheme == SCHEME && it.host == HOST }?.rawQuery
        }

        /** Percent-decoded fields, or null if one is repeated or badly encoded. */
        private fun fields(query: String): Map<String, String>? {
            val fields = linkedMapOf<String, String>()
            for (part in query.split('&')) {
                val key = decodeComponent(part.substringBefore('='))
                val value = decodeComponent(part.substringAfter('=', ""))
                if (key == null || value == null || fields.put(key, value) != null) return null
            }
            return fields
        }

        private fun decodeComponent(text: String): String? = runCatching {
            URLDecoder.decode(
                text,
                "UTF-8",
            )
        }.getOrNull()

        private fun decodeOrNull(text: String): ByteArray? = runCatching { Base64Url.decode(text) }.getOrNull()

        /** Valid direct addresses, each once, the first [MAX_URLS]. */
        private fun directUrls(urls: List<String>): List<String> = urls.filter(::isDirectUrl).distinct().take(MAX_URLS)

        /** Plain http or https with a host and no user info or fragment. */
        private fun isDirectUrl(value: String): Boolean {
            val uri = runCatching { URI(value) }.getOrNull()
            return uri != null &&
                uri.scheme?.lowercase() in DIRECT_SCHEMES &&
                !uri.host.isNullOrEmpty() &&
                uri.rawUserInfo == null &&
                uri.rawFragment == null
        }
    }
}
