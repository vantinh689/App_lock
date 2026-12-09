package com.kidguard.app.core.system.overlay

import android.content.Context
import android.content.Intent
import androidx.biometric.BiometricManager
import com.kidguard.app.ui.lockoverlay.BiometricAuthActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed interface BiometricAuthResult {
    data class Authenticated(val targetPackageName: String) : BiometricAuthResult
    data object Cancelled : BiometricAuthResult
    data class Failed(val reason: String) : BiometricAuthResult
}

@Singleton
class BiometricUnlockCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val biometricManager: BiometricManager
) {
    private val _authResults = MutableSharedFlow<BiometricAuthResult>(extraBufferCapacity = 4)
    val authResults: SharedFlow<BiometricAuthResult> = _authResults.asSharedFlow()

    fun isBiometricHardwareReady(): Boolean {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        return biometricManager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun requestBiometricPrompt(targetPackageName: String, targetAppLabel: String) {
        if (!isBiometricHardwareReady()) return
        val intent = Intent(context, BiometricAuthActivity::class.java).apply {
            putExtra(BiometricAuthActivity.EXTRA_TARGET_PACKAGE, targetPackageName)
            putExtra(BiometricAuthActivity.EXTRA_TARGET_LABEL, targetAppLabel)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        runCatching { context.startActivity(intent) }
    }

    fun publishResult(result: BiometricAuthResult) {
        _authResults.tryEmit(result)
    }
}
