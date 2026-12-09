// Adapted from Codync v2.58.3 apps/android/core (https://github.com/leepokai/Codync),
// Copyright 2026 Po Kai Lee, licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0).
// Changed for codync-spot: wrong sizes are ProtocolException (Malformed).

package dev.codyncspot.protocol

import org.bouncycastle.crypto.prng.FixedSecureRandom
import org.bouncycastle.pqc.crypto.xwing.XWingKEMExtractor
import org.bouncycastle.pqc.crypto.xwing.XWingKEMGenerator
import org.bouncycastle.pqc.crypto.xwing.XWingKeyGenerationParameters
import org.bouncycastle.pqc.crypto.xwing.XWingKeyPairGenerator
import org.bouncycastle.pqc.crypto.xwing.XWingPrivateKeyParameters
import org.bouncycastle.pqc.crypto.xwing.XWingPublicKeyParameters
import java.security.SecureRandom

/**
 * X-Wing (ML-KEM-768 + X25519, draft-connolly-cfrg-xwing-kem) from BouncyCastle's pure-Java code, so it runs on the
 * 32-bit Spot. Private keys are 32-byte seeds. BouncyCastle doesn't check sizes, so this does.
 */
internal object XWing {
    const val SEED_SIZE = 32
    const val PUBLIC_SIZE = 1216
    const val CIPHERTEXT_SIZE = 1120

    class Encapsulated(val ciphertext: ByteArray, val secret: ByteArray)

    fun publicKey(seed: ByteArray): ByteArray {
        if (seed.size != SEED_SIZE) malformed("An X-Wing seed is 32 bytes")
        // The generator draws exactly the 32-byte seed and expands it as the draft does.
        val generator = XWingKeyPairGenerator()
        generator.init(XWingKeyGenerationParameters(FixedSecureRandom(seed.copyOf())))
        return (generator.generateKeyPair().public as XWingPublicKeyParameters).encoded
    }

    /** The host's side; here only for tests. [random] is fixed only to reproduce the shared vectors. */
    fun encapsulate(publicKey: ByteArray, random: SecureRandom = SecureRandom()): Encapsulated {
        if (publicKey.size != PUBLIC_SIZE) malformed("An X-Wing public key is 1216 bytes")
        val result = XWingKEMGenerator(random).generateEncapsulated(XWingPublicKeyParameters(publicKey))
        return Encapsulated(result.encapsulation, result.secret)
    }

    fun decapsulate(seed: ByteArray, ciphertext: ByteArray): ByteArray {
        if (seed.size != SEED_SIZE) malformed("An X-Wing seed is 32 bytes")
        if (ciphertext.size != CIPHERTEXT_SIZE) malformed("An X-Wing ciphertext is 1120 bytes")
        return XWingKEMExtractor(XWingPrivateKeyParameters(seed.copyOf())).extractSecret(ciphertext)
    }
}
