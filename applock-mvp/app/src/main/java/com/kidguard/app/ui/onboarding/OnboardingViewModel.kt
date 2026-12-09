package com.kidguard.app.ui.onboarding

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kidguard.app.core.security.VaultAdminSessionManager
import com.kidguard.app.core.system.SystemProtectionPackages
import com.kidguard.app.core.system.accessibility.AccessibilityPermissionNavigator
import com.kidguard.app.core.system.accessibility.AccessibilityServiceStatusHelper
import com.kidguard.app.core.system.accessibility.ForegroundAppFallbackResolver
import com.kidguard.app.core.system.apps.InstalledAppInfo
import com.kidguard.app.core.system.apps.InstalledAppsScanner
import com.kidguard.app.core.system.overlay.BiometricUnlockCoordinator
import com.kidguard.app.core.system.oem.OemBatteryHelper
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.repository.LockedAppsRepository
import com.kidguard.app.domain.repository.SettingsRepository
import com.kidguard.app.domain.usecase.SetupCredentialsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Arrays
import javax.inject.Inject

enum class OnboardingStep(val index: Int, val total: Int = 4) {
    CREATE_CREDENTIAL(1),
    RECOVERY_BACKUP(2),
    TRUST_PERMISSIONS(3),
    SUGGESTED_PROTECTION(4)
}

data class OnboardingUiState(
    val currentStep: OnboardingStep = OnboardingStep.CREATE_CREDENTIAL,
    val selectedMethod: AuthMethod = AuthMethod.PIN,
    val selectedPinLength: Int = 4,
    val isConfirmStage: Boolean = false,
    val statusMessage: String? = null,
    val errorTriggerToken: Int = 0,
    val biometricHardwareAvailable: Boolean = false,
    val biometricEnabled: Boolean = false,
    val generatedRecoveryKey: String = "",
    val hasConfirmedRecoverySaved: Boolean = false,
    val optionalQuestion: String = "",
    val optionalAnswer: String = "",
    val showAccessibilityDisclosureDialog: Boolean = false,
    val isOverlayGranted: Boolean = false,
    val isAccessibilityEnabled: Boolean = false,
    val isUsageStatsGranted: Boolean = false,
    val isBatteryOptimizationIgnored: Boolean = false,
    val oemDisplayName: String = "",
    val suggestedApps: List<InstalledAppInfo> = emptyList(),
    val selectedPackagesToLock: Set<String> = emptySet(),
    val isCompleting: Boolean = false
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val setupCredentialsUseCase: SetupCredentialsUseCase,
    private val settingsRepository: SettingsRepository,
    private val lockedAppsRepository: LockedAppsRepository,
    private val installedAppsScanner: InstalledAppsScanner,
    private val accessibilityStatusHelper: AccessibilityServiceStatusHelper,
    private val accessibilityPermissionNavigator: AccessibilityPermissionNavigator,
    private val fallbackResolver: ForegroundAppFallbackResolver,
    private val oemBatteryHelper: OemBatteryHelper,
    private val biometricCoordinator: BiometricUnlockCoordinator,
    private val adminSessionManager: VaultAdminSessionManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private var firstPinDraft: CharArray? = null
    private var firstPatternDraft: List<Int>? = null

    init {
        val bioAvailable = biometricCoordinator.isBiometricHardwareReady()
        val oemStatus = oemBatteryHelper.evaluateHealthStatus()
        _uiState.update {
            it.copy(
                biometricHardwareAvailable = bioAvailable,
                biometricEnabled = bioAvailable,
                oemDisplayName = oemStatus.vendor.displayName
            )
        }
        refreshPermissionsStatus()
        preloadSuggestedApps()
    }

    private fun preloadSuggestedApps() {
        viewModelScope.launch {
            val allApps = installedAppsScanner.getInstalledApps()
            val suggested = allApps.filter { it.isSuggestedSensitive }.take(12)
            val preselected = suggested
                .filter { it.packageName in SystemProtectionPackages.AUTO_SUGGEST_CRITICAL }
                .map { it.packageName }
                .toSet()
            _uiState.update {
                it.copy(
                    suggestedApps = suggested,
                    selectedPackagesToLock = preselected
                )
            }
        }
    }

    fun refreshPermissionsStatus() {
        val overlay = Settings.canDrawOverlays(context)
        val accessibility = accessibilityStatusHelper.isServiceEnabledInSettings()
        val usageStats = fallbackResolver.hasUsageStatsPermission()
        val batteryIgnored = oemBatteryHelper.isIgnoringBatteryOptimizations()

        _uiState.update {
            it.copy(
                isOverlayGranted = overlay,
                isAccessibilityEnabled = accessibility,
                isUsageStatsGranted = usageStats,
                isBatteryOptimizationIgnored = batteryIgnored
            )
        }
    }

    fun selectAuthMode(method: AuthMethod, pinLength: Int = 4) {
        clearDraftSecrets()
        _uiState.update {
            it.copy(
                selectedMethod = method,
                selectedPinLength = pinLength.coerceIn(4, 6),
                isConfirmStage = false,
                statusMessage = null
            )
        }
    }

    fun toggleBiometricPreference(enabled: Boolean) {
        _uiState.update { it.copy(biometricEnabled = enabled) }
    }

    fun onPinSubmitted(pinChars: CharArray) {
        val state = _uiState.value
        if (!state.isConfirmStage) {
            clearDraftSecrets()
            firstPinDraft = pinChars.copyOf()
            Arrays.fill(pinChars, '\u0000')
            _uiState.update {
                it.copy(
                    isConfirmStage = true,
                    statusMessage = "Re-enter your PIN to confirm"
                )
            }
        } else {
            val expected = firstPinDraft
            if (expected != null && expected.contentEquals(pinChars)) {
                viewModelScope.launch {
                    val result = setupCredentialsUseCase.setupPin(pinChars)
                    clearDraftSecrets()
                    if (result.isSuccess) {
                        settingsRepository.setBiometricEnabled(_uiState.value.biometricEnabled)
                        prepareRecoveryStep()
                    } else {
                        _uiState.update {
                            it.copy(
                                isConfirmStage = false,
                                statusMessage = result.exceptionOrNull()?.message ?: "Invalid PIN",
                                errorTriggerToken = it.errorTriggerToken + 1
                            )
                        }
                    }
                }
            } else {
                Arrays.fill(pinChars, '\u0000')
                clearDraftSecrets()
                _uiState.update {
                    it.copy(
                        isConfirmStage = false,
                        statusMessage = "PINs did not match — please try again",
                        errorTriggerToken = it.errorTriggerToken + 1
                    )
                }
            }
        }
    }

    fun onPatternSubmitted(nodes: List<Int>) {
        if (nodes.size < 4) {
            _uiState.update {
                it.copy(
                    statusMessage = "Connect at least 4 dots",
                    errorTriggerToken = it.errorTriggerToken + 1
                )
            }
            return
        }

        val state = _uiState.value
        if (!state.isConfirmStage) {
            firstPatternDraft = nodes
            _uiState.update {
                it.copy(
                    isConfirmStage = true,
                    statusMessage = "Redraw pattern to confirm"
                )
            }
        } else {
            if (firstPatternDraft == nodes) {
                viewModelScope.launch {
                    val result = setupCredentialsUseCase.setupPattern(nodes)
                    clearDraftSecrets()
                    if (result.isSuccess) {
                        settingsRepository.setBiometricEnabled(_uiState.value.biometricEnabled)
                        prepareRecoveryStep()
                    } else {
                        _uiState.update {
                            it.copy(
                                isConfirmStage = false,
                                statusMessage = "Failed to store pattern",
                                errorTriggerToken = it.errorTriggerToken + 1
                            )
                        }
                    }
                }
            } else {
                clearDraftSecrets()
                _uiState.update {
                    it.copy(
                        isConfirmStage = false,
                        statusMessage = "Patterns did not match — start again",
                        errorTriggerToken = it.errorTriggerToken + 1
                    )
                }
            }
        }
    }

    private suspend fun prepareRecoveryStep() {
        val generatedKey = setupCredentialsUseCase.generateMandatoryRecoveryKey()
        _uiState.update {
            it.copy(
                currentStep = OnboardingStep.RECOVERY_BACKUP,
                generatedRecoveryKey = generatedKey,
                hasConfirmedRecoverySaved = false,
                statusMessage = null
            )
        }
    }

    fun setRecoverySavedConfirmation(confirmed: Boolean) {
        _uiState.update { it.copy(hasConfirmedRecoverySaved = confirmed) }
    }

    fun updateOptionalSecurityQuestion(question: String, answer: String) {
        _uiState.update { it.copy(optionalQuestion = question, optionalAnswer = answer) }
    }

    fun proceedFromRecoveryToPermissions() {
        val state = _uiState.value
        if (!state.hasConfirmedRecoverySaved) return
        viewModelScope.launch {
            if (state.optionalQuestion.isNotBlank() && state.optionalAnswer.isNotBlank()) {
                setupCredentialsUseCase.setupOptionalSecurityQuestion(
                    question = state.optionalQuestion,
                    answer = state.optionalAnswer
                )
            }
            // Clear plaintext recovery key from UI state once user moves past backup step
            _uiState.update {
                it.copy(
                    generatedRecoveryKey = "",
                    optionalAnswer = "",
                    currentStep = OnboardingStep.TRUST_PERMISSIONS
                )
            }
            refreshPermissionsStatus()
        }
    }

    fun buildOverlayPermissionIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildUsageAccessIntent(): Intent {
        return Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildBatteryOptimizationIntent(): Intent {
        return oemBatteryHelper.buildIgnoreBatteryOptimizationsIntent()
    }

    fun requestAccessibilityDisclosureModal() {
        _uiState.update { it.copy(showAccessibilityDisclosureDialog = true) }
    }

    fun dismissAccessibilityDisclosureModal() {
        _uiState.update { it.copy(showAccessibilityDisclosureDialog = false) }
    }

    fun acceptAccessibilityDisclosure(onLaunchIntent: (Intent) -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(showAccessibilityDisclosureDialog = false) }
            val intent = accessibilityPermissionNavigator.recordDisclosureConsentAndBuildIntent()
            onLaunchIntent(intent)
        }
    }

    fun proceedToSuggestedProtection() {
        _uiState.update { it.copy(currentStep = OnboardingStep.SUGGESTED_PROTECTION) }
    }

    fun toggleSuggestedPackage(packageName: String) {
        _uiState.update { state ->
            val updated = state.selectedPackagesToLock.toMutableSet()
            if (!updated.add(packageName)) {
                updated.remove(packageName)
            }
            state.copy(selectedPackagesToLock = updated)
        }
    }

    fun completeOnboarding() {
        if (_uiState.value.isCompleting) return
        _uiState.update { it.copy(isCompleting = true) }

        viewModelScope.launch {
            val state = _uiState.value
            val toLock = state.suggestedApps
                .filter { it.packageName in state.selectedPackagesToLock }
                .map { app ->
                    LockedApp(
                        packageName = app.packageName,
                        appLabel = app.appLabel,
                        isLocked = true,
                        fakeCrashEnabled = false,
                        category = app.category
                    )
                }
            lockedAppsRepository.upsertSuggestedApps(toLock)
            adminSessionManager.markAdminAuthenticated()
            settingsRepository.setMasterProtectionEnabled(true)
            settingsRepository.setOnboardingCompleted(true)
        }
    }

    private fun clearDraftSecrets() {
        firstPinDraft?.let { Arrays.fill(it, '\u0000') }
        firstPinDraft = null
        firstPatternDraft = null
    }

    override fun onCleared() {
        clearDraftSecrets()
        super.onCleared()
    }
}
