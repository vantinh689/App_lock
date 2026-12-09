package com.kidguard.app.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object PinSecurity {
    const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    const val PBKDF2_ITERATIONS = 120_000
    const val SALT_BYTES = 16
    const val KEY_LENGTH_BITS = 256
    const val HASH_VERSION_LEGACY_SHA256 = 1
    const val HASH_VERSION_PBKDF2 = 2
    const val MAX_ATTEMPTS_PER_WINDOW = 3
    val COOLDOWN_TIERS_MS = longArrayOf(60_000L, 300_000L, 900_000L)

    private const val RECOVERY_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val RECOVERY_CODE_RAW_LENGTH = 8
    private val secureRandom = SecureRandom()

    data class LockoutState(
        val failedAttempts: Int = 0,
        val strikeLevel: Int = 0,
        val cooldownStartElapsed: Long = 0L,
        val cooldownEndElapsed: Long = 0L,
        val cooldownEndWall: Long = 0L,
        val bootCount: Int = -1
    )

    data class FailureRecordResult(
        val newState: LockoutState,
        val remainingAttempts: Int,
        val triggeredCooldownMs: Long
    )

    data class HashRecord(
        val hashHex: String,
        val saltBase64: String,
        val iterations: Int = PBKDF2_ITERATIONS,
        val version: Int = HASH_VERSION_PBKDF2
    )

    data class VerifyResult(
        val matched: Boolean,
        val upgradedRecord: HashRecord? = null
    )

    fun generateSalt(size: Int = SALT_BYTES): ByteArray {
        return ByteArray(size).also { secureRandom.nextBytes(it) }
    }

    fun hashPbkdf2(secret: String, salt: ByteArray, iterations: Int = PBKDF2_ITERATIONS): String {
        val safeIterations = if (iterations > 0) iterations else PBKDF2_ITERATIONS
        val spec = PBEKeySpec(secret.toCharArray(), salt, safeIterations, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            val encoded = factory.generateSecret(spec).encoded
            encoded.joinToString("") { "%02x".format(it) }
        } finally {
            spec.clearPassword()
        }
    }

    fun hashLegacySha256(pin: String, salt: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(pin.toByteArray(Charsets.UTF_8))
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun createPinRecord(pin: String): HashRecord {
        val salt = generateSalt(SALT_BYTES)
        val hashHex = hashPbkdf2(pin, salt, PBKDF2_ITERATIONS)
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        return HashRecord(
            hashHex = hashHex,
            saltBase64 = saltB64,
            iterations = PBKDF2_ITERATIONS,
            version = HASH_VERSION_PBKDF2
        )
    }

    fun verifyPinWithMigration(
        pin: String,
        storedHashHex: String?,
        storedSaltBase64: String?,
        storedVersion: Int,
        storedIterations: Int = PBKDF2_ITERATIONS
    ): VerifyResult {
        if (pin.isEmpty() || storedHashHex.isNullOrBlank() || storedSaltBase64.isNullOrBlank()) {
            return VerifyResult(matched = false, upgradedRecord = null)
        }

        val salt = decodeBase64Safe(storedSaltBase64) ?: return VerifyResult(
            matched = false,
            upgradedRecord = null
        )
        val expectedBytes = storedHashHex.trim().lowercase(Locale.US).toByteArray(Charsets.UTF_8)

        return if (storedVersion <= HASH_VERSION_LEGACY_SHA256) {
            val legacyActual = hashLegacySha256(pin, salt).toByteArray(Charsets.UTF_8)
            val matched = MessageDigest.isEqual(legacyActual, expectedBytes)
            if (matched) {
                VerifyResult(matched = true, upgradedRecord = createPinRecord(pin))
            } else {
                VerifyResult(matched = false, upgradedRecord = null)
            }
        } else {
            val pbkdf2Actual = hashPbkdf2(pin, salt, storedIterations).toByteArray(Charsets.UTF_8)
            val matched = MessageDigest.isEqual(pbkdf2Actual, expectedBytes)
            VerifyResult(matched = matched, upgradedRecord = null)
        }
    }

    fun generateRecoveryCode(): String {
        val chars = CharArray(RECOVERY_CODE_RAW_LENGTH) {
            RECOVERY_CODE_ALPHABET[secureRandom.nextInt(RECOVERY_CODE_ALPHABET.length)]
        }
        val firstHalf = String(chars, 0, 4)
        val secondHalf = String(chars, 4, 4)
        return "$firstHalf-$secondHalf"
    }

    fun normalizeRecoveryCode(input: String): String {
        return input
            .uppercase(Locale.US)
            .filter { it.isLetterOrDigit() }
    }

    fun createRecoveryRecord(rawCode: String): HashRecord {
        val normalized = normalizeRecoveryCode(rawCode)
        require(normalized.length >= RECOVERY_CODE_RAW_LENGTH) {
            "Recovery code must have at least $RECOVERY_CODE_RAW_LENGTH alphanumeric characters"
        }
        val salt = generateSalt(SALT_BYTES)
        val hashHex = hashPbkdf2(normalized, salt, PBKDF2_ITERATIONS)
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        return HashRecord(
            hashHex = hashHex,
            saltBase64 = saltB64,
            iterations = PBKDF2_ITERATIONS,
            version = HASH_VERSION_PBKDF2
        )
    }

    fun verifyRecoveryCode(
        candidateInput: String,
        storedHashHex: String?,
        storedSaltBase64: String?,
        storedIterations: Int = PBKDF2_ITERATIONS
    ): Boolean {
        val normalized = normalizeRecoveryCode(candidateInput)
        if (normalized.length < RECOVERY_CODE_RAW_LENGTH ||
            storedHashHex.isNullOrBlank() ||
            storedSaltBase64.isNullOrBlank()
        ) {
            return false
        }
        val salt = decodeBase64Safe(storedSaltBase64) ?: return false
        val actual = hashPbkdf2(normalized, salt, storedIterations).toByteArray(Charsets.UTF_8)
        val expected = storedHashHex.trim().lowercase(Locale.US).toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(actual, expected)
    }

    fun recordFailedAttempt(
        current: LockoutState,
        nowElapsed: Long,
        nowWall: Long,
        bootCount: Int = -1
    ): FailureRecordResult {
        val attempts = current.failedAttempts + 1
        return if (attempts >= MAX_ATTEMPTS_PER_WINDOW) {
            val nextStrike = current.strikeLevel + 1
            val tierIdx = (nextStrike - 1).coerceIn(0, COOLDOWN_TIERS_MS.lastIndex)
            val durationMs = COOLDOWN_TIERS_MS[tierIdx]
            val updated = LockoutState(
                failedAttempts = 0,
                strikeLevel = nextStrike,
                cooldownStartElapsed = nowElapsed,
                cooldownEndElapsed = nowElapsed + durationMs,
                cooldownEndWall = nowWall + durationMs,
                bootCount = bootCount
            )
            FailureRecordResult(
                newState = updated,
                remainingAttempts = 0,
                triggeredCooldownMs = durationMs
            )
        } else {
            FailureRecordResult(
                newState = current.copy(failedAttempts = attempts),
                remainingAttempts = MAX_ATTEMPTS_PER_WINDOW - attempts,
                triggeredCooldownMs = 0L
            )
        }
    }

    fun computeCooldownRemainingSeconds(
        state: LockoutState,
        nowElapsed: Long,
        nowWall: Long,
        bootCount: Int = -1
    ): Int {
        if (state.cooldownEndElapsed <= 0L && state.cooldownEndWall <= 0L) return 0

        val sameBootSession = if (bootCount >= 0 && state.bootCount >= 0) {
            bootCount == state.bootCount && nowElapsed >= state.cooldownStartElapsed
        } else {
            state.cooldownEndElapsed > 0L && nowElapsed >= state.cooldownStartElapsed
        }

        val remMs = if (sameBootSession && state.cooldownEndElapsed > 0L) {
            state.cooldownEndElapsed - nowElapsed
        } else if (state.cooldownEndWall > 0L) {
            (state.cooldownEndWall - nowWall).coerceAtMost(COOLDOWN_TIERS_MS.last())
        } else {
            0L
        }
        return if (remMs > 0L) ((remMs + 999L) / 1000L).toInt() else 0
    }

    private fun decodeBase64Safe(raw: String): ByteArray? {
        return try {
            Base64.getMimeDecoder().decode(raw.trim())
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
