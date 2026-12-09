package com.kidguard.app.ui.navigation

import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.ui.components.OfflinePrivacyBadge
import com.kidguard.app.ui.components.PatternPad
import com.kidguard.app.ui.components.PinPad
import com.kidguard.app.ui.theme.VaultCardShape
import com.kidguard.app.ui.theme.VaultDialogShape
import com.kidguard.app.ui.theme.VaultPillShape
import com.kidguard.app.ui.theme.VaultThemeExtras

@Composable
fun VaultAdminGateScreen(
    state: RootDestinationState.AdminLocked,
    onSubmitPin: (CharArray) -> Unit,
    onSubmitPattern: (List<Int>) -> Unit,
    onBiometricSuccess: () -> Unit,
    onRecoverWithKey: (rawKey: String, newPin: String, cb: (Result<Unit>) -> Unit) -> Unit,
    onRecoverWithAnswer: (answer: String, newPin: String, cb: (Result<Unit>) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? AppCompatActivity
    val semantic = VaultThemeExtras.semanticColors
    var showRecoveryModal by remember { mutableStateOf(false) }

    val triggerBiometric: () -> Unit = {
        if (activity != null && state.showBiometric) {
            val executor = ContextCompat.getMainExecutor(activity)
            val prompt = BiometricPrompt(
                activity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        onBiometricSuccess()
                    }
                }
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock VaultGuard")
                .setSubtitle("Authenticate to manage protected apps")
                .setNegativeButtonText("Use PIN / Pattern")
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK
                )
                .setConfirmationRequired(false)
                .build()
            runCatching { prompt.authenticate(info) }
        }
    }

    LaunchedEffect(state.showBiometric) {
        if (state.showBiometric) {
            triggerBiometric()
        }
    }

    if (showRecoveryModal) {
        OfflineRecoveryResetDialog(
            securityQuestion = state.securityQuestion,
            onRecoverWithKey = onRecoverWithKey,
            onRecoverWithAnswer = onRecoverWithAnswer,
            onDismiss = { showRecoveryModal = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        OfflinePrivacyBadge()

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(VaultCardShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Unlock VaultGuard",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when {
                    state.lockoutRemainingSeconds > 0 ->
                        "Locked out — try again in ${state.lockoutRemainingSeconds}s"
                    state.errorMessage != null ->
                        "${state.errorMessage} (${state.failedAttempts} failed)"
                    state.authMethod == AuthMethod.PATTERN ->
                        "Draw your Master Pattern"
                    else ->
                        "Enter your ${state.pinLength}-digit Master PIN"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.errorMessage != null || state.lockoutRemainingSeconds > 0) {
                    semantic.dangerRed
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        if (state.authMethod == AuthMethod.PATTERN) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PatternPad(
                    isError = state.errorMessage != null || state.lockoutRemainingSeconds > 0,
                    enabled = state.lockoutRemainingSeconds <= 0,
                    onPatternCompleted = onSubmitPattern
                )
                if (state.showBiometric) {
                    Spacer(modifier = Modifier.height(14.dp))
                    IconButton(
                        onClick = triggerBiometric,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = "Biometric Unlock",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
        } else {
            PinPad(
                pinLength = state.pinLength,
                shuffleDigits = state.shufflePinPad,
                showBiometricButton = state.showBiometric,
                isLockedOut = state.lockoutRemainingSeconds > 0,
                errorTriggerToken = state.errorTriggerToken,
                onPinCompleted = onSubmitPin,
                onBiometricClick = triggerBiometric
            )
        }

        TextButton(onClick = { showRecoveryModal = true }) {
            Text(
                text = "Forgot PIN or Pattern? Use Offline Recovery",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun OfflineRecoveryResetDialog(
    securityQuestion: String?,
    onRecoverWithKey: (rawKey: String, newPin: String, cb: (Result<Unit>) -> Unit) -> Unit,
    onRecoverWithAnswer: (answer: String, newPin: String, cb: (Result<Unit>) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = VaultThemeExtras.semanticColors
    var useQuestionMode by remember { mutableStateOf(false) }
    var secretInput by remember { mutableStateOf("") }
    var newPinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        shape = VaultDialogShape,
        title = { Text("Offline Credential Recovery") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!securityQuestion.isNullOrBlank()) {
                    androidx.compose.foundation.layout.Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !useQuestionMode,
                            onClick = { useQuestionMode = false; errorMsg = null },
                            label = { Text("Recovery Key") }
                        )
                        FilterChip(
                            selected = useQuestionMode,
                            onClick = { useQuestionMode = true; errorMsg = null },
                            label = { Text("Security Question") }
                        )
                    }
                }

                if (useQuestionMode && !securityQuestion.isNullOrBlank()) {
                    Text(
                        text = securityQuestion,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    OutlinedTextField(
                        value = secretInput,
                        onValueChange = { secretInput = it; errorMsg = null },
                        label = { Text("Your Answer") },
                        singleLine = true,
                        shape = VaultCardShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = secretInput,
                        onValueChange = { secretInput = it; errorMsg = null },
                        label = { Text("Recovery Key (VG-XXXX-...)") },
                        singleLine = true,
                        shape = VaultCardShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = newPinInput,
                    onValueChange = { value ->
                        if (value.length <= 6 && value.all { it.isDigit() }) {
                            newPinInput = value
                            errorMsg = null
                        }
                    },
                    label = { Text("New 4–6 Digit PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    shape = VaultCardShape,
                    modifier = Modifier.fillMaxWidth()
                )

                errorMsg?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.dangerRed
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (newPinInput.length !in 4..6) {
                        errorMsg = "New PIN must be 4 to 6 digits"
                        return@Button
                    }
                    val callback: (Result<Unit>) -> Unit = { res ->
                        if (res.isSuccess) {
                            onDismiss()
                        } else {
                            errorMsg = res.exceptionOrNull()?.message ?: "Recovery verification failed"
                        }
                    }
                    if (useQuestionMode && !securityQuestion.isNullOrBlank()) {
                        onRecoverWithAnswer(secretInput, newPinInput, callback)
                    } else {
                        onRecoverWithKey(secretInput, newPinInput, callback)
                    }
                },
                shape = VaultPillShape
            ) {
                Text("Verify & Reset PIN")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
