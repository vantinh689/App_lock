package com.kidguard.app.domain.repository

import kotlinx.coroutines.flow.StateFlow

interface AuthRepository {
    val isCredentialConfiguredFlow: StateFlow<Boolean>
    fun isCredentialConfigured(): Boolean
    fun isRecoveryConfigured(): Boolean
    fun getConfiguredPinLength(): Int
    fun getSecurityQuestion(): String?

    /**
     * Hashes and persists a 4-6 digit PIN using PBKDF2-HMAC-SHA256 + random 256-bit salt
     * inside Keystore-backed EncryptedSharedPreferences. Wipes [pin] buffer before returning.
     */
    suspend fun setupPin(pin: CharArray): Result<Unit>

    /**
     * Verifies a PIN in constant time. Wipes [pin] buffer before returning.
     */
    suspend fun verifyPin(pin: CharArray): Boolean

    /**
     * Hashes and persists a 3x3 pattern (at least 4 unique nodes in 0..8).
     */
    suspend fun setupPattern(nodes: List<Int>): Result<Unit>

    /**
     * Verifies a 3x3 pattern in constant time.
     */
    suspend fun verifyPattern(nodes: List<Int>): Boolean

    /**
     * Generates a high-entropy offline Recovery Key (e.g., VG-XXXX-XXXX-XXXX-XXXX),
     * persists ONLY its salted PBKDF2 hash, and returns the raw key ONCE for user backup.
     */
    suspend fun generateAndStoreRecoveryKey(): String

    /**
     * Verifies a user-supplied offline Recovery Key against the stored salted hash.
     */
    suspend fun verifyRecoveryKey(rawKey: String): Boolean

    /**
     * Optional secondary recovery: stores question text and salted PBKDF2 hash of normalized answer.
     */
    suspend fun setupSecurityQuestion(question: String, answer: String): Result<Unit>

    /**
     * Verifies a security question answer against its stored salted PBKDF2 hash.
     */
    suspend fun verifySecurityAnswer(answer: String): Boolean
}
