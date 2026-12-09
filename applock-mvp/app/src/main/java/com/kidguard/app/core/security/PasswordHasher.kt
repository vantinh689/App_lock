package com.kidguard.app.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

data class SaltedHash(
    val hashBase64: String,
    val saltBase64: String,
    val iterations: Int
)

/**
 * Cryptographic credential hasher using PBKDF2-HMAC-SHA256 with 256-bit random salt
 * and constant-time digest comparison. Never logs or retains plaintext secrets.
 */
@Singleton
class PasswordHasher @Inject constructor() {

    private val secureRandom = SecureRandom()
    private val encoder = Base64.getEncoder().withoutPadding()
    private val decoder = Base64.getDecoder()

    fun hashSecret(secret: CharArray, iterations: Int = DEFAULT_ITERATIONS): SaltedHash {
        require(secret.isNotEmpty()) { "Secret must not be empty" }
        val salt = ByteArray(SALT_BYTE_LENGTH)
        secureRandom.nextBytes(salt)
        val derived = deriveKey(secret, salt, iterations)
        try {
            return SaltedHash(
                hashBase64 = encoder.encodeToString(derived),
                saltBase64 = encoder.encodeToString(salt),
                iterations = iterations
            )
        } finally {
            Arrays.fill(derived, 0.toByte())
            Arrays.fill(salt, 0.toByte())
        }
    }

    fun verifySecret(secret: CharArray, expected: SaltedHash): Boolean {
        if (secret.isEmpty() || expected.hashBase64.isBlank() || expected.saltBase64.isBlank()) {
            return false
        }
        val salt = try {
            decoder.decode(expected.saltBase64)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val expectedBytes = try {
            decoder.decode(expected.hashBase64)
        } catch (_: IllegalArgumentException) {
            Arrays.fill(salt, 0.toByte())
            return false
        }
        val actualBytes = deriveKey(
            secret = secret,
            salt = salt,
            iterations = expected.iterations.coerceAtLeast(MIN_ALLOWED_ITERATIONS)
        )
        return try {
            MessageDigest.isEqual(expectedBytes, actualBytes)
        } finally {
            Arrays.fill(salt, 0.toByte())
            Arrays.fill(expectedBytes, 0.toByte())
            Arrays.fill(actualBytes, 0.toByte())
        }
    }

    private fun deriveKey(secret: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(secret, salt, iterations, DERIVED_KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(ALGORITHM)
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private const val ALGORITHM = "PBKDF2WithHmacSHA256"
        const val DEFAULT_ITERATIONS = 120_000
        private const val MIN_ALLOWED_ITERATIONS = 10_000
        private const val SALT_BYTE_LENGTH = 32
        private const val DERIVED_KEY_BITS = 256
    }
}
