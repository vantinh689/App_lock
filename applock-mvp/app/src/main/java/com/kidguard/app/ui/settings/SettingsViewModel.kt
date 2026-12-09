package com.kidguard.app.ui.settings

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kidguard.app.core.system.admin.DeviceAdminManager
import com.kidguard.app.core.system.camera.IntruderSelfieManager
import com.kidguard.app.core.system.oem.OemBatteryHealthStatus
import com.kidguard.app.core.system.oem.OemBatteryHelper
import com.kidguard.app.core.system.oem.OemVendor
import com.kidguard.app.core.system.overlay.BiometricUnlockCoordinator
import com.kidguard.app.core.system.tamper.AntiTamperSessionManager
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.model.RelockPolicy
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.domain.repository.SettingsRepository
import com.kidguard.app.domain.usecase.SetupCredentialsUseCase
import com.kidguard.app.domain.usecase.VerifyUnlockCredentialUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val config: SecurityConfig = SecurityConfig(),
    val biometricHardwareReady: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val isDeviceAdminActive: Boolean = false,
    val oemHealth: OemBatteryHealthStatus = OemBatteryHealthStatus(
        vendor = OemVendor.GENERIC,
        manufacturerName = "Android",
        isBatteryOptimizationDisabled = false,
        requiresOemAutostartCheck = false,
        hasDirectOemSettingsScreen = false,
        checklistSteps = emptyList()
    ),
    val newlyRotatedRecoveryKey: String? = null,
    val credentialChangeFeedback: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val setupCredentialsUseCase: SetupCredentialsUseCase,
    private val verifyUnlockCredentialUseCase: VerifyUnlockCredentialUseCase,
    private val antiTamperSessionManager: AntiTamperSessionManager,
    private val biometricCoordinator: BiometricUnlockCoordinator,
    private val intruderSelfieManager: IntruderSelfieManager,
    private val deviceAdminManager: DeviceAdminManager,
    private val oemBatteryHelper: OemBatteryHelper
) : ViewModel() {

    private data class RuntimeEnvState(
        val bioReady: Boolean = false,
        val cameraGranted: Boolean = false,
        val adminActive: Boolean = false,
        val oemHealth: OemBatteryHealthStatus,
        val rotatedRecoveryKey: String? = null,
        val feedback: String? = null
    )

    private val envFlow = MutableStateFlow(
        RuntimeEnvState(
            bioReady = biometricCoordinator.isBiometricHardwareReady(),
            cameraGranted = intruderSelfieManager.hasCameraPermission(),
            adminActive = deviceAdminManager.isDeviceAdminActive(),
            oemHealth = oemBatteryHelper.evaluateHealthStatus()
        )
    )

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.securityConfigFlow,
        envFlow
    ) { config, env ->
        SettingsUiState(
            config = config,
            biometricHardwareReady = env.bioReady,
            hasCameraPermission = env.cameraGranted,
            isDeviceAdminActive = env.adminActive,
            oemHealth = env.oemHealth,
            newlyRotatedRecoveryKey = env.rotatedRecoveryKey,
            credentialChangeFeedback = env.feedback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState()
    )

    fun refreshSystemStatus() {
        val adminActive = deviceAdminManager.isDeviceAdminActive()
        envFlow.update {
            it.copy(
                bioReady = biometricCoordinator.isBiometricHardwareReady(),
                cameraGranted = intruderSelfieManager.hasCameraPermission(),
                adminActive = adminActive,
                oemHealth = oemBatteryHelper.evaluateHealthStatus()
            )
        }
        viewModelScope.launch {
            settingsRepository.setAntiUninstallEnabled(adminActive)
        }
    }

    fun setMasterProtection(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setMasterProtectionEnabled(enabled)
        }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBiometricEnabled(enabled)
        }
    }

    fun setShufflePinPad(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setShufflePinPad(enabled)
        }
    }

    fun setRelockPolicy(policy: RelockPolicy, timeoutMinutes: Int) {
        viewModelScope.launch {
            settingsRepository.setRelockPolicy(policy, timeoutMinutes)
        }
    }

    fun setStrictRecentsProtection(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setStrictRecentsProtectionEnabled(enabled)
        }
    }

    fun setIntruderSelfie(enabled: Boolean, maxAttempts: Int) {
        viewModelScope.launch {
            settingsRepository.setIntruderSelfieConfig(enabled, maxAttempts)
            refreshSystemStatus()
        }
    }

    fun updateMasterPin(newPin: CharArray) {
        viewModelScope.launch {
            val res = setupCredentialsUseCase.setupPin(newPin)
            envFlow.update {
                it.copy(
                    feedback = if (res.isSuccess) "Master PIN updated securely" else "PIN must be 4–6 digits"
                )
            }
        }
    }

    fun updateMasterPattern(nodes: List<Int>) {
        viewModelScope.launch {
            val res = setupCredentialsUseCase.setupPattern(nodes)
            envFlow.update {
                it.copy(
                    feedback = if (res.isSuccess) "Master Pattern updated securely" else "Connect at least 4 dots"
                )
            }
        }
    }

    fun clearFeedback() {
        envFlow.update { it.copy(feedback = null) }
    }

    fun rotateRecoveryKey() {
        viewModelScope.launch {
            val newKey = setupCredentialsUseCase.generateMandatoryRecoveryKey()
            envFlow.update { it.copy(rotatedRecoveryKey = newKey) }
        }
    }

    fun dismissRotatedRecoveryKey() {
        envFlow.update { it.copy(rotatedRecoveryKey = null) }
    }

    fun buildEnableDeviceAdminIntent(): Intent = deviceAdminManager.buildEnableAdminIntent()

    fun disableDeviceAdmin() {
        antiTamperSessionManager.unlockAdminSession(
            AntiTamperSessionManager.DEFAULT_UNLOCK_DURATION_MS
        )
        deviceAdminManager.removeActiveAdminIfEnabled()
        viewModelScope.launch {
            settingsRepository.setAntiUninstallEnabled(false)
            refreshSystemStatus()
        }
    }

    fun verifyPinForDisableAndUninstall(
        pinChars: CharArray,
        onAuthorized: (Intent) -> Unit,
        onRejected: () -> Unit
    ) {
        viewModelScope.launch {
            val valid = verifyUnlockCredentialUseCase.verifyPin(pinChars)
            if (valid) {
                executeAuthorizedUninstallPrep(onAuthorized)
            } else {
                onRejected()
            }
        }
    }

    fun verifyPatternForDisableAndUninstall(
        nodes: List<Int>,
        onAuthorized: (Intent) -> Unit,
        onRejected: () -> Unit
    ) {
        viewModelScope.launch {
            val valid = verifyUnlockCredentialUseCase.verifyPattern(nodes)
            if (valid) {
                executeAuthorizedUninstallPrep(onAuthorized)
            } else {
                onRejected()
            }
        }
    }

    private suspend fun executeAuthorizedUninstallPrep(onAuthorized: (Intent) -> Unit) {
        // 1. Grant 30-second anti-tamper bypass so PackageInstaller uninstall dialog is allowed
        antiTamperSessionManager.unlockAdminSession(
            AntiTamperSessionManager.DEFAULT_UNLOCK_DURATION_MS
        )
        // 2. Remove active Device Administrator policy (`dpm.removeActiveAdmin`)
        deviceAdminManager.removeActiveAdminIfEnabled()
        settingsRepository.setAntiUninstallEnabled(false)
        settingsRepository.setMasterProtectionEnabled(false)
        refreshSystemStatus()
        // 3. Emit `Intent.ACTION_DELETE` to uninstall cleanly
        onAuthorized(deviceAdminManager.buildUninstallAppIntent())
    }

    fun buildIgnoreBatteryOptimizationIntent(): Intent =
        oemBatteryHelper.buildIgnoreBatteryOptimizationsIntent()

    fun buildOemBackgroundSettingsIntent(): Intent =
        oemBatteryHelper.buildOemAutostartOrBackgroundIntent()
}
