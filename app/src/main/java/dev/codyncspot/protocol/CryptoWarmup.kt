package dev.codyncspot.protocol

import java.security.SecureRandom

/**
 * Loads and runs the handshake's crypto once with throwaway keys (#82), so the first real handshake doesn't pay for
 * class loading and Ed25519's precomputed tables on the Spot's slow CPU. Call it on a background thread at launch.
 * Nothing it makes is kept or used.
 */
object CryptoWarmup {
    fun run(random: SecureRandom = SecureRandom()) {
        val seed = ByteArray(Crypto.KEY_SIZE)
        try {
            random.nextBytes(seed)
            val key = DeviceKey(seed)
            Crypto.verify(key.publicKey, seed, key.sign(seed))
            random.nextBytes(seed)
            XWing.publicKey(seed)
        } finally {
            seed.fill(0)
        }
    }
}
