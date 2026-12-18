package com.kidguard.app.domain.usecase

import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.repository.AuthRepository
import com.kidguard.app.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import java.util.Arrays
import javax.inject.Inject

class RecoverAccessUseCase @Inject constructor(
    private val authRepository: AuthRepository,
    private val settingsRepository: SettingsRepository
) {
    suspend fun resetPinWithRecoveryKey(rawRecoveryKey: String, newPin: CharArray): Result<Unit> {
        return try {
            if (!authRepository.verifyRecoveryKey(rawRecoveryKey)) {
                Arrays.fill(newPin, '\u0000')
                return Result.failure(IllegalArgumentException("Invalid recovery key"))
            }
            val length = newPin.size
            authRepository.setupPin(newPin).onSuccess {
                settingsRepository.setAuthMethod(AuthMethod.PIN, pinLength = length)
            }
        } catch (t: Throwable) {
            Arrays.fill(newPin, '\u0000')
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    suspend fun resetPinWithSecurityAnswer(answer: String, newPin: CharArray): Result<Unit> {
        return try {
            if (!authRepository.verifySecurityAnswer(answer)) {
                Arrays.fill(newPin, '\u0000')
                return Result.failure(IllegalArgumentException("Incorrect recovery answer"))
            }
            val length = newPin.size
            authRepository.setupPin(newPin).onSuccess {
                settingsRepository.setAuthMethod(AuthMethod.PIN, pinLength = length)
            }
        } catch (t: Throwable) {
            Arrays.fill(newPin, '\u0000')
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }
}
