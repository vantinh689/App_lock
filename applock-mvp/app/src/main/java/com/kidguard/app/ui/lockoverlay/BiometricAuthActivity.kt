package com.kidguard.app.ui.lockoverlay

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.kidguard.app.core.system.overlay.BiometricAuthResult
import com.kidguard.app.core.system.overlay.BiometricUnlockCoordinator
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Translucent, zero-animation FragmentActivity used strictly to host AndroidX BiometricPrompt
 * while the TYPE_APPLICATION_OVERLAY Compose lock screen masks the underlying app.
 */
@AndroidEntryPoint
class BiometricAuthActivity : AppCompatActivity() {

    @Inject
    lateinit var biometricCoordinator: BiometricUnlockCoordinator

    private var activePrompt: BiometricPrompt? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val targetPackage = intent?.getStringExtra(EXTRA_TARGET_PACKAGE)
        val targetLabel = intent?.getStringExtra(EXTRA_TARGET_LABEL).orEmpty().ifBlank { "Protected App" }
        if (targetPackage.isNullOrBlank()) {
            closeSilently()
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    biometricCoordinator.publishResult(
                        BiometricAuthResult.Authenticated(targetPackage)
                    )
                    closeSilently()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    ) {
                        biometricCoordinator.publishResult(BiometricAuthResult.Cancelled)
                    } else {
                        biometricCoordinator.publishResult(
                            BiometricAuthResult.Failed(errString.toString())
                        )
                    }
                    closeSilently()
                }
            }
        )
        activePrompt = prompt

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock $targetLabel")
            .setSubtitle("Verify your identity to continue")
            .setNegativeButtonText("Use PIN / Pattern")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .setConfirmationRequired(false)
            .build()

        runCatching {
            prompt.authenticate(promptInfo)
        }.onFailure {
            closeSilently()
        }
    }

    private fun closeSilently() {
        activePrompt = null
        if (!isFinishing) {
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val EXTRA_TARGET_PACKAGE = "extra_target_package"
        const val EXTRA_TARGET_LABEL = "extra_target_label"
    }
}
