// Adapted from Codync v2.58.3 apps/android/core (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: only the channel primitives (no mailbox, push or SAS), and authentication failures are
// ProtocolException.

package dev.codyncspot.protocol

import org.bouncycastle.crypto.InvalidCipherTextException
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Channel primitives (remote-relay section 6). The algorithms come from BouncyCastle; the labels are Codync's. */
internal object Crypto {
    const val KEY_SIZE = 32
    const val SIGNATURE_SIZE = 64
    private const val TAG_BITS = 128
    private const val HMAC = "HmacSHA256"

    fun sha256(vararg parts: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        parts.forEach(digest::update)
        return digest.digest()
    }

    fun signingPublic(seed: ByteArray): ByteArray {
        require(seed.size == KEY_SIZE) { "An Ed25519 seed is 32 bytes" }
        return Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
    }

    fun sign(seed: ByteArray, input: ByteArray): ByteArray {
        require(seed.size == KEY_SIZE) { "An Ed25519 seed is 32 bytes" }
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(seed, 0))
        signer.update(input, 0, input.size)
        return signer.generateSignature()
    }

    fun verify(publicKey: ByteArray, input: ByteArray, signature: ByteArray): Boolean {
        if (publicKey.size != KEY_SIZE || signature.size != SIGNATURE_SIZE) return false
        val verifier = Ed25519Signer()
        verifier.init(false, Ed25519PublicKeyParameters(publicKey, 0))
        verifier.update(input, 0, input.size)
        return verifier.verifySignature(signature)
    }

    /** HKDF-SHA256 extract (RFC 5869). */
    fun hkdfExtract(salt: ByteArray, ikm: ByteArray): ByteArray = hmac(salt, ikm)

    /** HKDF-SHA256 expand to one 32-byte block, all the protocol needs. */
    fun hkdfExpand(prk: ByteArray, info: String): ByteArray = hmac(prk, info.toByteArray() + byteArrayOf(1))

    /** The input of the hello signature (remote-relay section 6.2). */
    fun hs1Input(cid: ByteArray, dk: ByteArray, ekD: ByteArray, nonce: ByteArray): ByteArray =
        "codync/hs1/v2".toByteArray() + cid + dk + ekD + nonce

    /** TH: what the welcome signature signs and the HKDF salt; binds device key, ephemeral key, nonce, ciphertext. */
    fun transcriptHash(cid: ByteArray, dk: ByteArray, ekD: ByteArray, nonce: ByteArray, ct: ByteArray): ByteArray =
        sha256("codync/hs2/v2".toByteArray(), cid, dk, ekD, nonce, ct)

    /** ChaCha20-Poly1305; a tag that doesn't verify is [ProtocolException.Kind.Authentication]. */
    fun chacha(encrypt: Boolean, key: ByteArray, nonce: ByteArray, aad: ByteArray, input: ByteArray): ByteArray {
        val cipher = ChaCha20Poly1305()
        cipher.init(encrypt, AEADParameters(KeyParameter(key), TAG_BITS, nonce, aad))
        val output = ByteArray(cipher.getOutputSize(input.size))
        return try {
            val written = cipher.processBytes(input, 0, input.size, output, 0)
            output.copyOf(written + cipher.doFinal(output, written))
        } catch (error: InvalidCipherTextException) {
            throw ProtocolException(
                ProtocolException.Kind.Authentication,
                "Encrypted frame failed authentication",
                error,
            )
        }
    }

    private fun hmac(key: ByteArray, input: ByteArray): ByteArray {
        val mac = Mac.getInstance(HMAC)
        mac.init(SecretKeySpec(key, HMAC))
        return mac.doFinal(input)
    }
}
