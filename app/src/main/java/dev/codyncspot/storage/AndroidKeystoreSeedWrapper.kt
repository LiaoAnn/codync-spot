package dev.codyncspot.storage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Version 1 envelope: version byte, 12-byte random IV, ciphertext and 128-bit authentication tag. */
internal class AndroidKeystoreSeedWrapper : SeedWrapper {
    override fun wrap(seed: ByteArray): ByteArray {
        require(seed.size == SEED_SIZE)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: generateKey())
        check(cipher.iv.size == IV_SIZE)
        return byteArrayOf(VERSION) + cipher.iv + cipher.doFinal(seed)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        require(wrapped.size == 1 + IV_SIZE + SEED_SIZE + TAG_BYTES && wrapped[0] == VERSION)
        val key = existingKey() ?: throw java.security.InvalidKeyException("Device key unavailable")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key,
            GCMParameterSpec(TAG_BITS, wrapped.copyOfRange(1, 1 + IV_SIZE)),
        )
        return cipher.doFinal(wrapped.copyOfRange(1 + IV_SIZE, wrapped.size))
    }

    override fun deleteKey() {
        keyStore().deleteEntry(ALIAS)
    }

    private fun existingKey(): SecretKey? = keyStore().getKey(ALIAS, null) as? SecretKey

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun generateKey(): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setKeySize(KEY_BITS)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generateKey()
        }

    companion object {
        private const val ALIAS = "dev.codyncspot.storage.device-seed.v1"
        private const val VERSION: Byte = 1
        private const val SEED_SIZE = 32
        private const val IV_SIZE = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = 16
        private const val KEY_BITS = 256
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
