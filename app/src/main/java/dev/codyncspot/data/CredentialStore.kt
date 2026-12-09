package dev.codyncspot.data

import dev.codyncspot.model.HostId

/** This Spot's device key and its paired hosts. Implemented by #15 (Android Keystore); tests use a fake. */
interface CredentialStore {
    /** The 32-byte Ed25519 seed of this install's device key, made on first use; one key for every host. A copy. */
    fun deviceSeed(): ByteArray

    /** Paired hosts in pairing order. */
    fun hosts(): List<PairedHost>

    /** Add [host], or replace the one with the same id in place. */
    fun saveHost(host: PairedHost)

    /** Forget one host; the device key stays. */
    fun removeHost(id: HostId)

    /** Forget every host and the device key (a new key is made on next use). */
    fun clearAll()
}

/**
 * What pairing leaves behind for one host. Never the pairing link or its code.
 *
 * @property signKey the host's Ed25519 signing public key, base64url without padding (pinned; verifies `welcome.sig`).
 * @property urls the link's direct addresses (the host's tailnet address among them), tried in order. Private:
 *   [toString] leaves them out, and they never go to logs.
 * @property device `hello.device` ([dev.codyncspot.model.HostRef.deviceFromWire]).
 */
data class PairedHost(
    val id: HostId,
    val name: String,
    val device: String?,
    val signKey: String,
    val urls: List<String>,
    val pairedAtMillis: Long,
) {
    override fun toString(): String = "PairedHost(id=${id.computerId}, name=$name, device=$device, urls=${urls.size})"
}
