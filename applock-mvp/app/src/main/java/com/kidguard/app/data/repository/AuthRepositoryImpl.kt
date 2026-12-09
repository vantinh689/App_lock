package com.kidguard.app.data.repository

import com.kidguard.app.core.security.CredentialKeyValueStore
import com.kidguard.app.core.security.PasswordHasher
import com.kidguard.app.core.security.RecoveryKeyGenerator
import com.kidguard.app.di.DefaultDispatcher
import com.kidguard.app.domain.repository.AuthRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.Arrays
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val credentialStore: CredentialKeyValueStore,
    private val passwordHasher: PasswordHasher,
    private val recoveryKeyGenerator: RecoveryKeyGenerator,
    @DefaultDispatcher private val cpuDispatcher: CoroutineDispatcher
) : AuthRepository {

    private val _isCredentialConfiguredFlow = MutableStateFlow(false)
    override val isCredentialConfiguredFlow: StateFlow<Boolean> = _isCredentialConfiguredFlow.asStateFlow()

    override fun isCredentialConfigured(): Boolean {
        val configured = credentialStore.containsHash(PREFIX_PIN) ||
            credentialStore.containsHash(PREFIX_PATTERN)
        _isCredentialConfiguredFlow.value = configured
        return configured
    }

    override fun isRecoveryConfigured(): Boolean {
        return credentialStore.containsHash(PREFIX_RECOVERY_KEY) ||
            credentialStore.containsHash(PREFIX_SECURITY_ANSWER)
    }

    override fun getConfiguredPinLength(): Int {
        return credentialStore.getInt(KEY_PIN_LENGTH, 4).coerceIn(4, 6)
    }

    override fun getSecurityQuestion(): String? {
        return credentialStore.getString(KEY_SECURITY_QUESTION)?.takeIf { it.isNotBlank() }
    }

    override suspend fun setupPin(pin: CharArray): Result<Unit> = withContext(cpuDispatcher) {
        try {
            if (pin.size !in MIN_PIN_LENGTH..MAX_PIN_LENGTH || !pin.all { it in '0'..'9' }) {
                return@withContext Result.failure(
                    IllegalArgumentException("PIN must be between 4 and 6 numeric digits")
                )
            }
            val saltedHash = passwordHasher.hashSecret(pin)
            credentialStore.putSaltedHash(
                prefix = PREFIX_PIN,
                saltedHash = saltedHash,
                extraIntKey = KEY_PIN_LENGTH,
                extraIntValue = pin.size
            )
            _isCredentialConfiguredFlow.value = true
            Result.success(Unit)
        } finally {
            Arrays.fill(pin, '\u0000')
        }
    }

    override suspend fun verifyPin(pin: CharArray): Boolean = withContext(cpuDispatcher) {
        try {
            if (pin.size !in MIN_PIN_LENGTH..MAX_PIN_LENGTH || !pin.all { it in '0'..'9' }) {
                return@withContext false
            }
            val stored = credentialStore.readSaltedHash(PREFIX_PIN) ?: return@withContext false
            passwordHasher.verifySecret(pin, stored)
        } finally {
            Arrays.fill(pin, '\u0000')
        }
    }

    override suspend fun setupPattern(nodes: List<Int>): Result<Unit> = withContext(cpuDispatcher) {
        if (
            nodes.size < MIN_PATTERN_NODES ||
            nodes.distinct().size != nodes.size ||
            !nodes.all { it in 0..8 }
        ) {
            return@withContext Result.failure(
                IllegalArgumentException("Pattern must connect at least 4 unique dots")
            )
        }
        val secret = CharArray(nodes.size) { idx -> ('0'.code + nodes[idx]).toChar() }
        try {
            val saltedHash = passwordHasher.hashSecret(secret)
            credentialStore.putSaltedHash(prefix = PREFIX_PATTERN, saltedHash = saltedHash)
            _isCredentialConfiguredFlow.value = true
            Result.success(Unit)
        } finally {
            Arrays.fill(secret, '\u0000')
        }
    }

    override suspend fun verifyPattern(nodes: List<Int>): Boolean = withContext(cpuDispatcher) {
        if (
            nodes.size < MIN_PATTERN_NODES ||
            nodes.distinct().size != nodes.size ||
            !nodes.all { it in 0..8 }
        ) {
            return@withContext false
        }
        val stored = credentialStore.readSaltedHash(PREFIX_PATTERN) ?: return@withContext false
        val secret = CharArray(nodes.size) { idx -> ('0'.code + nodes[idx]).toChar() }
        try {
            passwordHasher.verifySecret(secret, stored)
        } finally {
            Arrays.fill(secret, '\u0000')
        }
    }

    override suspend fun generateAndStoreRecoveryKey(): String = withContext(cpuDispatcher) {
        val formattedKey = recoveryKeyGenerator.generateFormattedKey()
        val normalizedChars = recoveryKeyGenerator.normalizeToCharArray(formattedKey)
        try {
            val saltedHash = passwordHasher.hashSecret(normalizedChars)
            credentialStore.putSaltedHash(prefix = PREFIX_RECOVERY_KEY, saltedHash = saltedHash)
            formattedKey
        } finally {
            Arrays.fill(normalizedChars, '\u0000')
        }
    }

    override suspend fun verifyRecoveryKey(rawKey: String): Boolean = withContext(cpuDispatcher) {
        val stored = credentialStore.readSaltedHash(PREFIX_RECOVERY_KEY) ?: return@withContext false
        val normalizedChars = recoveryKeyGenerator.normalizeToCharArray(rawKey)
        try {
            if (normalizedChars.size != RecoveryKeyGenerator.RAW_KEY_LENGTH) {
                return@withContext false
            }
            passwordHasher.verifySecret(normalizedChars, stored)
        } finally {
            Arrays.fill(normalizedChars, '\u0000')
        }
    }

    override suspend fun setupSecurityQuestion(
        question: String,
        answer: String
    ): Result<Unit> = withContext(cpuDispatcher) {
        val trimmedQuestion = question.trim()
        val normalizedAnswer = normalizeAnswer(answer)
        if (trimmedQuestion.length < 4 || normalizedAnswer.size < 2) {
            Arrays.fill(normalizedAnswer, '\u0000')
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a valid security question and answer")
            )
        }
        try {
            val saltedHash = passwordHasher.hashSecret(normalizedAnswer)
            credentialStore.putString(KEY_SECURITY_QUESTION, trimmedQuestion)
            credentialStore.putSaltedHash(prefix = PREFIX_SECURITY_ANSWER, saltedHash = saltedHash)
            Result.success(Unit)
        } finally {
            Arrays.fill(normalizedAnswer, '\u0000')
        }
    }

    override suspend fun verifySecurityAnswer(answer: String): Boolean = withContext(cpuDispatcher) {
        val stored = credentialStore.readSaltedHash(PREFIX_SECURITY_ANSWER) ?: return@withContext false
        val normalizedAnswer = normalizeAnswer(answer)
        try {
            if (normalizedAnswer.isEmpty()) return@withContext false
            passwordHasher.verifySecret(normalizedAnswer, stored)
        } finally {
            Arrays.fill(normalizedAnswer, '\u0000')
        }
    }

    private fun normalizeAnswer(rawAnswer: String): CharArray {
        return rawAnswer
            .trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)
            .toCharArray()
    }

    companion object {
        private const val MIN_PIN_LENGTH = 4
        private const val MAX_PIN_LENGTH = 6
        private const val MIN_PATTERN_NODES = 4

        private const val PREFIX_PIN = "pin"
        private const val PREFIX_PATTERN = "pattern"
        private const val PREFIX_RECOVERY_KEY = "recovery_key"
        private const val PREFIX_SECURITY_ANSWER = "sec_answer"

        private const val KEY_PIN_LENGTH = "pin_length"
        private const val KEY_SECURITY_QUESTION = "sec_question_text"
    }
}
