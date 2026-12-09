package com.kidguard.app.ui.navigation

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kidguard.app.core.security.VaultAdminSessionManager
import com.kidguard.app.core.system.accessibility.FailedUnlockAttemptHandler
import com.kidguard.app.core.system.overlay.BiometricUnlockCoordinator
import com.kidguard.app.core.system.tamper.AntiTamperSessionManager
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.domain.repository.AuthRepository
import com.kidguard.app.domain.repository.IntruderLogRepository
import com.kidguard.app.domain.repository.SettingsRepository
import com.kidguard.app.domain.usecase.RecoverAccessUseCase
import com.kidguard.app.domain.usecase.VerifyUnlockCredentialUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Arrays
import javax.inject.Inject

sealed interface RootDestinationState {
    data object Loading : RootDestinationState
    data object Onboarding : RootDestinationState
    data class AdminLocked(
        val authMethod: AuthMethod,
        val pinLength: Int,
        val shufflePinPad: Boolean,
        val showBiometric: Boolean,
        val securityQuestion: String?,
        val failedAttempts: Int,
        val lockoutRemainingSeconds: Int,
        val errorTriggerToken: Int,
        val errorMessage: String?
    ) : RootDestinationState
    data class UnlockedVault(val intruderCount: Int) : RootDestinationState
}

@HiltViewModel
class VaultRootViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    intruderLogRepository: IntruderLogRepository,
    private val adminSessionManager: VaultAdminSessionManager,
    private val verifyCredentialUseCase: VerifyUnlockCredentialUseCase,
    private val recoverAccessUseCase: RecoverAccessUseCase,
    private val biometricCoordinator: BiometricUnlockCoordinator,
    private val failedUnlockAttemptHandler: FailedUnlockAttemptHandler,
    private val antiTamperSessionManager: AntiTamperSessionManager
) : ViewModel() {

    private data class GateFeedback(
        val isReady: Boolean = false,
        val securityQuestionCached: String? = null,
        val failedAttempts: Int = 0,
        val lockoutRemainingSec: Int = 0,
        val errorToken: Int = 0,
        val errorMessage: String? = null
    )

    private val feedbackFlow = MutableStateFlow(GateFeedback())
    private var cooldownTickerJob: Job? = null

    @Volatile
    private var lockoutUntilElapsedMs: Long = 0L

    @Volatile
    private var externalSettingsGraceUntilElapsedMs: Long = 0L

    init {
        viewModelScope.launch {
            authRepository.isCredentialConfigured()
            val question = authRepository.getSecurityQuestion()
            feedbackFlow.update {
                it.copy(
                    isReady = true,
                    securityQuestionCached = question
                )
            }
        }
    }

    val rootState: StateFlow<RootDestinationState> = combine(
        feedbackFlow,
        settingsRepository.securityConfigFlow,
        authRepository.isCredentialConfiguredFlow,
        adminSessionManager.isAdminVerified,
        intruderLogRepository.intruderCountFlow
    ) { feedback, config, hasCredentials, isVerified, intruderCount ->
        buildRootState(
            feedback = feedback,
            config = config,
            hasCredentials = hasCredentials,
            isVerified = isVerified,
            intruderCount = intruderCount
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RootDestinationState.Loading
    )

    private fun buildRootState(
        feedback: GateFeedback,
        config: SecurityConfig,
        hasCredentials: Boolean,
        isVerified: Boolean,
        intruderCount: Int
    ): RootDestinationState {
        if (!feedback.isReady) return RootDestinationState.Loading
        if (!config.isOnboardingCompleted || !hasCredentials) {
            return RootDestinationState.Onboarding
        }
        if (!isVerified) {
            return RootDestinationState.AdminLocked(
                authMethod = if (config.authMethod == AuthMethod.PATTERN) AuthMethod.PATTERN else AuthMethod.PIN,
                pinLength = config.pinLength,
                shufflePinPad = config.shufflePinPad,
                showBiometric = config.biometricEnabled && biometricCoordinator.isBiometricHardwareReady(),
                securityQuestion = feedback.securityQuestionCached,
                failedAttempts = feedback.failedAttempts,
                lockoutRemainingSeconds = feedback.lockoutRemainingSec,
                errorTriggerToken = feedback.errorToken,
                errorMessage = feedback.errorMessage
            )
        }
        return RootDestinationState.UnlockedVault(intruderCount = intruderCount)
    }

    fun verifyAdminPin(pinChars: CharArray) {
        if (currentLockoutSeconds() > 0) {
            Arrays.fill(pinChars, '\u0000')
            return
        }
        viewModelScope.launch {
            val ok = verifyCredentialUseCase.verifyPin(pinChars)
            if (ok) {
                resetFailuresAndUnlock()
            } else {
                recordAdminFailure("Incorrect Master PIN")
            }
        }
    }

    fun verifyAdminPattern(nodes: List<Int>) {
        if (currentLockoutSeconds() > 0) return
        viewModelScope.launch {
            val ok = verifyCredentialUseCase.verifyPattern(nodes)
            if (ok) {
                resetFailuresAndUnlock()
            } else {
                recordAdminFailure("Incorrect Master Pattern")
            }
        }
    }

    fun onBiometricAdminVerified() {
        resetFailuresAndUnlock()
    }

    fun recoverWithOfflineKey(
        rawRecoveryKey: String,
        newPinText: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val cooldown = currentLockoutSeconds()
        if (cooldown > 0) {
            onResult(Result.failure(IllegalStateException("Locked out — wait ${cooldown}s")))
            return
        }
        viewModelScope.launch {
            val result = recoverAccessUseCase.resetPinWithRecoveryKey(
                rawRecoveryKey = rawRecoveryKey,
                newPin = newPinText.toCharArray()
            )
            if (result.isSuccess) {
                resetFailuresAndUnlock()
            } else {
                recordAdminFailure("Invalid Recovery Key")
            }
            onResult(result)
        }
    }

    fun recoverWithSecurityAnswer(
        answer: String,
        newPinText: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val cooldown = currentLockoutSeconds()
        if (cooldown > 0) {
            onResult(Result.failure(IllegalStateException("Locked out — wait ${cooldown}s")))
            return
        }
        viewModelScope.launch {
            val result = recoverAccessUseCase.resetPinWithSecurityAnswer(
                answer = answer,
                newPin = newPinText.toCharArray()
            )
            if (result.isSuccess) {
                resetFailuresAndUnlock()
            } else {
                recordAdminFailure("Incorrect Recovery Answer")
            }
            onResult(result)
        }
    }

    private fun resetFailuresAndUnlock() {
        lockoutUntilElapsedMs = 0L
        cooldownTickerJob?.cancel()
        feedbackFlow.update {
            it.copy(
                failedAttempts = 0,
                lockoutRemainingSec = 0,
                errorMessage = null
            )
        }
        adminSessionManager.markAdminAuthenticated()
    }

    private suspend fun recordAdminFailure(reason: String) {
        val nextFailures = feedbackFlow.value.failedAttempts + 1
        var cooldownSec = 0
        if (nextFailures % BRUTE_FORCE_WINDOW == 0) {
            lockoutUntilElapsedMs = SystemClock.elapsedRealtime() + BRUTE_FORCE_COOLDOWN_MS
            cooldownSec = (BRUTE_FORCE_COOLDOWN_MS / 1_000L).toInt()
            startCooldownTicker()
        }
        feedbackFlow.update {
            it.copy(
                failedAttempts = nextFailures,
                lockoutRemainingSec = cooldownSec,
                errorToken = it.errorToken + 1,
                errorMessage = reason
            )
        }

        val config = settingsRepository.securityConfigFlow.first()
        failedUnlockAttemptHandler.onFailedAttempt(
            targetPackageName = "com.kidguard.app",
            targetAppLabel = "VaultGuard Admin",
            consecutiveFailures = nextFailures,
            maxAllowedAttempts = config.intruderMaxAttempts,
            intruderSelfieEnabled = config.intruderSelfieEnabled
        )
    }

    private fun currentLockoutSeconds(): Int {
        val remainingMs = lockoutUntilElapsedMs - SystemClock.elapsedRealtime()
        return if (remainingMs > 0L) ((remainingMs + 999L) / 1_000L).toInt() else 0
    }

    private fun startCooldownTicker() {
        cooldownTickerJob?.cancel()
        cooldownTickerJob = viewModelScope.launch {
            while (true) {
                val sec = currentLockoutSeconds()
                feedbackFlow.update { it.copy(lockoutRemainingSec = sec) }
                if (sec <= 0) break
                delay(500L)
            }
        }
    }

    fun markLaunchingExternalSystemSettings() {
        externalSettingsGraceUntilElapsedMs = SystemClock.elapsedRealtime() + 90_000L
        // Grant temporary 30-second anti-tamper admin window when authenticated owner launches OS Settings
        antiTamperSessionManager.unlockAdminSession(
            AntiTamperSessionManager.DEFAULT_UNLOCK_DURATION_MS
        )
    }

    /**
     * Immediately consumes any pending external-settings grace window as soon as the owner
     * returns to VaultGuard, preventing subsequent background transitions from skipping re-auth.
     */
    fun onAppResumed() {
        externalSettingsGraceUntilElapsedMs = 0L
    }

    fun onAppStopped(isChangingConfigurations: Boolean) {
        if (isChangingConfigurations) return
        if (SystemClock.elapsedRealtime() < externalSettingsGraceUntilElapsedMs) {
            return
        }
        adminSessionManager.revokeAdminAuthentication()
    }

    companion object {
        private const val BRUTE_FORCE_WINDOW = 5
        private const val BRUTE_FORCE_COOLDOWN_MS = 30_000L
    }
}
