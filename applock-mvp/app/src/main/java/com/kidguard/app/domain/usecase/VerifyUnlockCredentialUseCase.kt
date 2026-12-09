package com.kidguard.app.domain.usecase

import com.kidguard.app.domain.repository.AuthRepository
import javax.inject.Inject

class VerifyUnlockCredentialUseCase @Inject constructor(
    private val authRepository: AuthRepository
) {
    suspend fun verifyPin(pin: CharArray): Boolean = authRepository.verifyPin(pin)

    suspend fun verifyPattern(nodes: List<Int>): Boolean = authRepository.verifyPattern(nodes)
}
