package com.calc.pvt.notes

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Arrays
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Handles GZIP compression + AES-256-GCM encryption (AndroidKeyStore hardware-backed key)
 * and PBKDF2WithHmacSHA256 PIN hashing with per-user 16-byte random salt and
 * constant-time verification. Zero external crypto libraries; zero sensitive logging.
 */
class NotesCryptoManager internal constructor(
    private val keyProvider: () -> SecretKey = { getOrCreateKeyStoreKey() }
) {

    private val secureRandom = SecureRandom()

    fun encrypt(plaintextUtf8: ByteArray): ByteArray {
        val compressed = compressGzip(plaintextUtf8)
        val iv = ByteArray(GCM_IV_LENGTH)
        secureRandom.nextBytes(iv)

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            keyProvider(),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        val cipherBytes = cipher.doFinal(compressed)

        val out = ByteArray(1 + GCM_IV_LENGTH + cipherBytes.size)
        out[0] = ENVELOPE_VERSION_1
        System.arraycopy(iv, 0, out, 1, GCM_IV_LENGTH)
        System.arraycopy(cipherBytes, 0, out, 1 + GCM_IV_LENGTH, cipherBytes.size)
        return out
    }

    fun decrypt(payload: ByteArray): ByteArray {
        val minSize = 1 + GCM_IV_LENGTH + GCM_MIN_TAG_BYTES
        if (payload.size < minSize || payload[0] != ENVELOPE_VERSION_1) {
            throw IllegalArgumentException("Invalid encrypted vault payload")
        }

        val iv = payload.copyOfRange(1, 1 + GCM_IV_LENGTH)
        val cipherBytes = payload.copyOfRange(1 + GCM_IV_LENGTH, payload.size)

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            keyProvider(),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        val compressed = cipher.doFinal(cipherBytes)
        return decompressGzip(compressed)
    }

    fun generateSalt(): ByteArray {
        val salt = ByteArray(PIN_SALT_BYTES)
        secureRandom.nextBytes(salt)
        return salt
    }

    fun hashPin(
        pinChars: CharArray,
        salt: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS
    ): ByteArray {
        val spec = PBEKeySpec(pinChars, salt, iterations, PIN_KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun verifyPin(
        pinChars: CharArray,
        salt: ByteArray,
        expectedHash: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS
    ): Boolean {
        val computed = hashPin(pinChars, salt, iterations)
        return try {
            constantTimeEquals(computed, expectedHash)
        } finally {
            Arrays.fill(computed, 0.toByte())
        }
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "calc_notes_vault_aes256_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"

        private const val ENVELOPE_VERSION_1: Byte = 0x01
        const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
        private const val GCM_MIN_TAG_BYTES = 16

        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
        const val PIN_SALT_BYTES = 16
        const val PIN_KEY_BITS = 256
        const val PBKDF2_ITERATIONS = 100_000
        private const val MAX_DECOMPRESSED_BYTES = 16 * 1024 * 1024

        fun compressGzip(input: ByteArray): ByteArray {
            val baos = ByteArrayOutputStream()
            GZIPOutputStream(baos).use { gzip ->
                gzip.write(input)
            }
            return baos.toByteArray()
        }

        fun decompressGzip(compressed: ByteArray): ByteArray {
            val bais = ByteArrayInputStream(compressed)
            val baos = ByteArrayOutputStream()
            GZIPInputStream(bais).use { gzip ->
                val buffer = ByteArray(4096)
                var total = 0
                while (true) {
                    val read = gzip.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_DECOMPRESSED_BYTES) {
                        throw IllegalStateException("Vault payload exceeds safety limit")
                    }
                    baos.write(buffer, 0, read)
                }
            }
            return baos.toByteArray()
        }

        fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
            if (a.size != b.size) return false
            var diff = 0
            for (i in a.indices) {
                diff = diff or (a[i].toInt() xor b[i].toInt())
            }
            return diff == 0
        }

        fun encodeBase64(bytes: ByteArray): String {
            return Base64.getEncoder().encodeToString(bytes)
        }

        fun decodeBase64(encoded: String): ByteArray {
            return Base64.getDecoder().decode(encoded)
        }

        private fun getOrCreateKeyStoreKey(): SecretKey {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                KEYSTORE_PROVIDER
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // Random 12-byte IV is generated per encryption via SecureRandom
                .setRandomizedEncryptionRequired(false)
                .build()

            keyGenerator.init(spec)
            return keyGenerator.generateKey()
        }
    }
}
