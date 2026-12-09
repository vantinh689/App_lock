package com.kidguard.app.domain.usecase

import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.repository.AuthRepository
import com.kidguard.app.domain.repository.SettingsRepository
import javax.inject.Inject

class SetupCredentialsUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val settingsRepository: SettingsRepository
) {
    suspend fun setupPin(pin: CharArray): Result<Unit> {
        val length = pin.size
        return authRepository.setupPin(pin).onSuccess {
            settingsRepository.setAuthMethod(AuthMethod.PIN, pinLength = length)
        }
    }

    suspend fun setupPattern(nodes: List<Int>): Result<Unit> {
        return authRepository.setupPattern(nodes).onSuccess {
            settingsRepository.setAuthMethod(AuthMethod.PATTERN)
        }
    }

    suspend fun generateMandatoryRecoveryKey(): String {
        return authRepository.generateAndStoreRecoveryKey()
    }

    suspend fun setupOptionalSecurityQuestion(question: String, answer: String): Result<Unit> {
        return authRepository.setupSecurityQuestion(question, answer)
    }
}
