package com.kidguard.app.ui.onboarding

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.ui.components.OfflinePrivacyBadge
import com.kidguard.app.ui.components.PatternPad
import com.kidguard.app.ui.components.PermissionRationaleCard
import com.kidguard.app.ui.components.PinPad
import com.kidguard.app.ui.theme.VaultCardShape
import com.kidguard.app.ui.theme.VaultDialogShape
import com.kidguard.app.ui.theme.VaultPillShape
import com.kidguard.app.ui.theme.VaultThemeExtras

@Composable
fun OnboardingScreen(
    viewModel: OnboardingViewModel,
    onPrepareExternalNavigation: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionsStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (state.showAccessibilityDisclosureDialog) {
        GooglePlayAccessibilityDisclosureDialog(
            onAccept = {
                viewModel.acceptAccessibilityDisclosure { intent ->
                    onPrepareExternalNavigation()
                    runCatching { context.startActivity(intent) }
                }
            },
            onDecline = { viewModel.dismissAccessibilityDisclosureModal() }
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            // Top Step Progress Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Step ${state.currentStep.index} of ${state.currentStep.total}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                OfflinePrivacyBadge()
            }
            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { state.currentStep.index.toFloat() / state.currentStep.total.toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(VaultPillShape)
            )
            Spacer(modifier = Modifier.height(20.dp))

            when (state.currentStep) {
                OnboardingStep.CREATE_CREDENTIAL -> CredentialSetupStep(
                    state = state,
                    onSelectMode = viewModel::selectAuthMode,
                    onToggleBiometric = viewModel::toggleBiometricPreference,
                    onPinSubmitted = viewModel::onPinSubmitted,
                    onPatternSubmitted = viewModel::onPatternSubmitted
                )

                OnboardingStep.RECOVERY_BACKUP -> RecoveryBackupStep(
                    state = state,
                    onCopyKey = { copySensitiveRecoveryKey(context, state.generatedRecoveryKey) },
                    onConfirmSaved = viewModel::setRecoverySavedConfirmation,
                    onUpdateQuestion = viewModel::updateOptionalSecurityQuestion,
                    onContinue = viewModel::proceedFromRecoveryToPermissions
                )

                OnboardingStep.TRUST_PERMISSIONS -> TrustPermissionsStep(
                    state = state,
                    onGrantOverlay = {
                        onPrepareExternalNavigation()
                        runCatching { context.startActivity(viewModel.buildOverlayPermissionIntent()) }
                    },
                    onGrantAccessibility = { viewModel.requestAccessibilityDisclosureModal() },
                    onGrantBattery = {
                        onPrepareExternalNavigation()
                        runCatching { context.startActivity(viewModel.buildBatteryOptimizationIntent()) }
                    },
                    onGrantUsageAccess = {
                        onPrepareExternalNavigation()
                        runCatching { context.startActivity(viewModel.buildUsageAccessIntent()) }
                    },
                    onContinue = viewModel::proceedToSuggestedProtection
                )

                OnboardingStep.SUGGESTED_PROTECTION -> SuggestedProtectionStep(
                    state = state,
                    onTogglePackage = viewModel::toggleSuggestedPackage,
                    onActivateShield = viewModel::completeOnboarding
                )
            }
        }
    }
}

@Composable
private fun CredentialSetupStep(
    state: OnboardingUiState,
    onSelectMode: (AuthMethod, Int) -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onPinSubmitted: (CharArray) -> Unit,
    onPatternSubmitted: (List<Int>) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (state.isConfirmStage) "Confirm Master Lock" else "Create Master Lock",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = state.statusMessage
                ?: "Salted & hashed with PBKDF2-SHA256 inside Android Hardware Keystore.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Auth Mode Selector Chips
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.selectedMethod == AuthMethod.PIN && state.selectedPinLength == 4,
                onClick = { onSelectMode(AuthMethod.PIN, 4) },
                label = { Text("4-Digit PIN") }
            )
            FilterChip(
                selected = state.selectedMethod == AuthMethod.PIN && state.selectedPinLength == 6,
                onClick = { onSelectMode(AuthMethod.PIN, 6) },
                label = { Text("6-Digit PIN") }
            )
            FilterChip(
                selected = state.selectedMethod == AuthMethod.PATTERN,
                onClick = { onSelectMode(AuthMethod.PATTERN, 4) },
                label = { Text("Pattern") }
            )
        }

        if (state.biometricHardwareAvailable) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Enable Fingerprint / Face Unlock",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Switch(
                    checked = state.biometricEnabled,
                    onCheckedChange = onToggleBiometric
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (state.selectedMethod == AuthMethod.PATTERN) {
            PatternPad(
                onPatternCompleted = onPatternSubmitted
            )
        } else {
            PinPad(
                pinLength = state.selectedPinLength,
                errorTriggerToken = state.errorTriggerToken,
                resetKey = "${state.selectedPinLength}_${state.isConfirmStage}",
                onPinCompleted = onPinSubmitted
            )
        }
    }
}

@Composable
private fun RecoveryBackupStep(
    state: OnboardingUiState,
    onCopyKey: () -> Unit,
    onConfirmSaved: (Boolean) -> Unit,
    onUpdateQuestion: (String, String) -> Unit,
    onContinue: () -> Unit
) {
    var copiedFeedback by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(
                text = "Save Your Offline Recovery Key",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Because VaultGuard is 100% offline with zero servers, this one-time key is the only way to reset a forgotten PIN or Pattern.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(18.dp))

            Card(
                shape = VaultCardShape,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = state.generatedRecoveryKey,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = {
                            onCopyKey()
                            copiedFeedback = true
                        },
                        shape = VaultPillShape
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (copiedFeedback) "Copied to Clipboard" else "Copy Recovery Key")
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Optional: Secondary Security Question",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = state.optionalQuestion,
                onValueChange = { onUpdateQuestion(it, state.optionalAnswer) },
                label = { Text("Security Question (e.g., First childhood street?)") },
                singleLine = true,
                shape = VaultCardShape,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = state.optionalAnswer,
                onValueChange = { onUpdateQuestion(state.optionalQuestion, it) },
                label = { Text("Answer (salted & hashed locally)") },
                singleLine = true,
                shape = VaultCardShape,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(VaultCardShape)
                    .clickable { onConfirmSaved(!state.hasConfirmedRecoverySaved) }
                    .padding(vertical = 6.dp)
            ) {
                Checkbox(
                    checked = state.hasConfirmedRecoverySaved,
                    onCheckedChange = onConfirmSaved
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "I have written down or saved my offline Recovery Key safely.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onContinue,
            enabled = state.hasConfirmedRecoverySaved,
            shape = VaultPillShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("Continue to Protection Setup", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun TrustPermissionsStep(
    state: OnboardingUiState,
    onGrantOverlay: () -> Unit,
    onGrantAccessibility: () -> Unit,
    onGrantBattery: () -> Unit,
    onGrantUsageAccess: () -> Unit,
    onContinue: () -> Unit
) {
    val corePermissionsReady = state.isOverlayGranted && state.isAccessibilityEnabled

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Enable Zero-Delay Shield",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "VaultGuard requests only the exact OS capabilities needed to lock apps instantaneously — with zero network permission in its manifest.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermissionRationaleCard(
                icon = Icons.Outlined.Layers,
                title = "1. Display Over Other Apps",
                rationale = "Renders your secure PIN/Biometric lock shield immediately on top of protected apps.",
                actionLabel = "Grant Overlay Permission",
                isGranted = state.isOverlayGranted,
                onActionClick = onGrantOverlay
            )

            PermissionRationaleCard(
                icon = Icons.Outlined.AccessibilityNew,
                title = "2. Zero-Delay Foreground Detector",
                rationale = "Detects foreground app launches instantaneously with near-zero battery usage.",
                actionLabel = "Review Disclosure & Enable",
                isGranted = state.isAccessibilityEnabled,
                onActionClick = onGrantAccessibility
            )

            PermissionRationaleCard(
                icon = Icons.Outlined.BatterySaver,
                title = "3. ${state.oemDisplayName} Battery Guard",
                rationale = "Prevents the OS battery optimizer from putting your lock service to sleep.",
                actionLabel = "Set Unrestricted Battery",
                isGranted = state.isBatteryOptimizationIgnored,
                onActionClick = onGrantBattery,
                isOptional = true
            )

            PermissionRationaleCard(
                icon = Icons.Outlined.QueryStats,
                title = "4. Hybrid Usage Access Fallback",
                rationale = "Provides a backup foreground check when unlocking your phone straight into an open app.",
                actionLabel = "Enable Usage Access",
                isGranted = state.isUsageStatsGranted,
                onActionClick = onGrantUsageAccess,
                isOptional = true
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = onContinue,
            shape = VaultPillShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                text = if (corePermissionsReady) "Choose Protected Apps" else "Continue (Finish Permissions Later)",
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun SuggestedProtectionStep(
    state: OnboardingUiState,
    onTogglePackage: (String) -> Unit,
    onActivateShield: () -> Unit
) {
    val semantic = VaultThemeExtras.semanticColors

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "Recommended Anti-Bypass Shield",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Locking System Settings and Google Play prevents intruders from force-stopping VaultGuard or revoking permissions.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(16.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.suggestedApps.forEach { app ->
                    val isChecked = app.packageName in state.selectedPackagesToLock
                    Card(
                        shape = VaultCardShape,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isChecked) {
                                semantic.protectedGreen.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onTogglePackage(app.packageName) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.appLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (app.isAutoSuggestedCritical) {
                                        "Critical Anti-Bypass Protection"
                                    } else {
                                        "Sensitive Personal App"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (app.isAutoSuggestedCritical) {
                                        semantic.protectedGreen
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Switch(
                                checked = isChecked,
                                onCheckedChange = { onTogglePackage(app.packageName) }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = onActivateShield,
            enabled = !state.isCompleting,
            shape = VaultPillShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            Icon(imageVector = Icons.Outlined.Shield, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Activate VaultGuard (${state.selectedPackagesToLock.size} Locked)",
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

/**
 * Prominent, non-dismissible in-app disclosure modal strictly satisfying Google Play's
 * AccessibilityService User Data & Prominent Disclosure Policy.
 */
@Composable
fun GooglePlayAccessibilityDisclosureDialog(
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { /* Non-dismissible: explicit user choice required */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        shape = VaultDialogShape,
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(VaultCardShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.AccessibilityNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        },
        title = {
            Text(
                text = "Accessibility Service Disclosure",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "VaultGuard uses the Android AccessibilityService API solely to:\n1. Detect when a protected app opens in the foreground so your lock screen appears without delay.\n2. Guard VaultGuard's own System Settings & Package Installer screens against unauthorized Force Stop or uninstallation.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "• VaultGuard never reads messages, passwords, or personal content inside your other apps.\n• VaultGuard requests zero INTERNET permission — zero personal or usage data ever leaves your device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OfflinePrivacyBadge()
            }
        },
        confirmButton = {
            Button(
                onClick = onAccept,
                shape = VaultPillShape
            ) {
                Text("Agree & Open Settings")
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline) {
                Text("Not Now")
            }
        }
    )
}

private fun copySensitiveRecoveryKey(context: Context, key: String) {
    if (key.isBlank()) return
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText("VaultGuard Recovery Key", key)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    clipboard.setPrimaryClip(clip)
}
