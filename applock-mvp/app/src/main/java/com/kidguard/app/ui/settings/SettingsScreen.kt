package com.kidguard.app.ui.settings

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.CameraFront
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.model.RelockPolicy
import com.kidguard.app.ui.components.OfflinePrivacyBadge
import com.kidguard.app.ui.components.PatternPad
import com.kidguard.app.ui.components.PinPad
import com.kidguard.app.ui.theme.VaultCardShape
import com.kidguard.app.ui.theme.VaultDialogShape
import com.kidguard.app.ui.theme.VaultPillShape
import com.kidguard.app.ui.theme.VaultThemeExtras

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onPrepareExternalNavigation: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val semantic = VaultThemeExtras.semanticColors

    var showChangeCredentialDialog by remember { mutableStateOf(false) }
    var showCameraRationaleDialog by remember { mutableStateOf(false) }
    var showDeviceAdminRationaleDialog by remember { mutableStateOf(false) }
    var adminAction by remember { mutableStateOf<AdminAction?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.setIntruderSelfie(true, state.config.intruderMaxAttempts)
        } else {
            viewModel.refreshSystemStatus()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Pre-permission rationale before Camera permission prompt
    if (showCameraRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showCameraRationaleDialog = false },
            shape = VaultDialogShape,
            title = { Text("Enable Intruder Selfie?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "VaultGuard uses the front camera silently only when someone fails to unlock a protected app ${state.config.intruderMaxAttempts} times in a row.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Photos are encrypted immediately in RAM with hardware AES-256-GCM inside private storage and never appear in your public Gallery.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OfflinePrivacyBadge()
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCameraRationaleDialog = false
                        onPrepareExternalNavigation()
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    shape = VaultPillShape
                ) {
                    Text("Allow Camera")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCameraRationaleDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Pre-permission rationale before Android Device Admin screen
    if (showDeviceAdminRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showDeviceAdminRationaleDialog = false },
            shape = VaultDialogShape,
            title = { Text("Enable Anti-Uninstall Shield?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Activating Android Device Administrator prevents intruders from uninstalling or force-stopping VaultGuard to bypass your locked apps.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "VaultGuard requests zero enterprise wipe policies. You can turn this off here anytime in one tap before uninstalling.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OfflinePrivacyBadge()
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeviceAdminRationaleDialog = false
                        onPrepareExternalNavigation()
                        runCatching { context.startActivity(viewModel.buildEnableDeviceAdminIntent()) }
                    },
                    shape = VaultPillShape
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeviceAdminRationaleDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Rotated Recovery Key display modal
    state.newlyRotatedRecoveryKey?.let { freshKey ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRotatedRecoveryKey,
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            shape = VaultDialogShape,
            title = { Text("New Offline Recovery Key") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Your previous recovery key has been replaced. Save this new key offline:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = freshKey,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(
                        onClick = { copySensitive(context, freshKey) },
                        shape = VaultPillShape
                    ) {
                        Text("Copy Key")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = viewModel::dismissRotatedRecoveryKey,
                    shape = VaultPillShape
                ) {
                    Text("I Saved It")
                }
            }
        )
    }

    if (showChangeCredentialDialog) {
        ChangeCredentialDialog(
            onSavePin = { pin ->
                viewModel.updateMasterPin(pin)
                showChangeCredentialDialog = false
            },
            onSavePattern = { pattern ->
                viewModel.updateMasterPattern(pattern)
                showChangeCredentialDialog = false
            },
            onDismiss = { showChangeCredentialDialog = false }
        )
    }

    adminAction?.let { action ->
        val scope = rememberCoroutineScope()
        var verifying by remember(action) { mutableStateOf(false) }
        fun verify(onError: () -> Unit, check: suspend () -> Boolean) {
            verifying = true
            scope.launch {
                val valid = check()
                if (adminAction != action) return@launch
                verifying = false
                if (valid) {
                    adminAction = null
                    viewModel.completeAdminAction(action) { intent ->
                        onPrepareExternalNavigation()
                        runCatching { context.startActivity(intent) }
                    }
                } else {
                    onError()
                }
            }
        }
        VerifyAdminActionDialog(
            action = action,
            authMethod = state.config.authMethod,
            pinLength = state.config.pinLength,
            shufflePinPad = state.config.shufflePinPad,
            onVerifyPin = { pin, onError ->
                if (verifying) pin.fill('\u0000')
                else verify(onError) { viewModel.verifyAdminPin(pin) }
            },
            onVerifyPattern = { nodes, onError ->
                if (!verifying) verify(onError) { viewModel.verifyAdminPattern(nodes) }
            },
            onDismiss = { adminAction = null }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Security & Engine",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            OfflinePrivacyBadge(text = "Zero Telemetry")
        }

        // 1. Master Protection & Authentication Card
        SettingsSectionCard(title = "Authentication & Stealth") {
            SettingToggleRow(
                title = "Master App Lock Shield",
                subtitle = if (state.config.isMasterProtectionEnabled) {
                    "Active — zero-delay foreground blocking enabled"
                } else {
                    "Paused — locked apps are currently unguarded"
                },
                checked = state.config.isMasterProtectionEnabled,
                onCheckedChange = viewModel::setMasterProtection
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            if (state.biometricHardwareReady) {
                SettingToggleRow(
                    title = "Biometric Unlock",
                    subtitle = "Unlock apps instantly via Fingerprint or Face",
                    checked = state.config.biometricEnabled,
                    onCheckedChange = viewModel::setBiometricEnabled
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (state.config.authMethod != AuthMethod.PATTERN) {
                SettingToggleRow(
                    title = "Shuffle PIN Keypad",
                    subtitle = "Randomizes digit positions on each lock screen against shoulder-surfing",
                    checked = state.config.shufflePinPad,
                    onCheckedChange = viewModel::setShufflePinPad
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = { showChangeCredentialDialog = true },
                    shape = VaultPillShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.LockReset, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Change Lock")
                }

                OutlinedButton(
                    onClick = viewModel::rotateRecoveryKey,
                    shape = VaultPillShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Key, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New Recovery")
                }
            }
        }

        // 2. Smart Re-Lock Policy Card
        SettingsSectionCard(title = "Smart Re-Lock Policy") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Choose when unlocked apps automatically re-lock:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = state.config.relockPolicy == RelockPolicy.IMMEDIATELY,
                    onClick = {
                        viewModel.setRelockPolicy(RelockPolicy.IMMEDIATELY, state.config.relockTimeoutMinutes)
                    },
                    label = { Text("Immediately") }
                )
                FilterChip(
                    selected = state.config.relockPolicy == RelockPolicy.ON_SCREEN_OFF,
                    onClick = {
                        viewModel.setRelockPolicy(RelockPolicy.ON_SCREEN_OFF, state.config.relockTimeoutMinutes)
                    },
                    label = { Text("After Screen Off") }
                )
                FilterChip(
                    selected = state.config.relockPolicy == RelockPolicy.AFTER_TIMEOUT,
                    onClick = {
                        viewModel.setRelockPolicy(RelockPolicy.AFTER_TIMEOUT, state.config.relockTimeoutMinutes)
                    },
                    label = { Text("After Timeout") }
                )
            }

            if (state.config.relockPolicy == RelockPolicy.AFTER_TIMEOUT) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 5, 15).forEach { mins ->
                        FilterChip(
                            selected = state.config.relockTimeoutMinutes == mins,
                            onClick = { viewModel.setRelockPolicy(RelockPolicy.AFTER_TIMEOUT, mins) },
                            label = { Text("${mins}m") }
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

            SettingToggleRow(
                title = "Strict Recents Protection",
                subtitle = "Immediately re-locks apps when opening SystemUI Recents / Overview so tapping from Recents never bypasses the lock",
                checked = state.config.strictRecentsProtectionEnabled,
                onCheckedChange = viewModel::setStrictRecentsProtection
            )
        }

        // 3. Intruder Selfie Card
        SettingsSectionCard(title = "Intruder Selfie (CameraX)") {
            SettingToggleRow(
                title = "Silent Front-Camera Capture",
                subtitle = "Encrypts intruder photo in private storage after repeated wrong attempts",
                checked = state.config.intruderSelfieEnabled && state.hasCameraPermission,
                onCheckedChange = { wantEnabled ->
                    if (wantEnabled && !state.hasCameraPermission) {
                        showCameraRationaleDialog = true
                    } else {
                        viewModel.setIntruderSelfie(wantEnabled, state.config.intruderMaxAttempts)
                    }
                }
            )

            if (state.config.intruderSelfieEnabled && state.hasCameraPermission) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Capture after failed attempts:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 5).forEach { attempts ->
                        FilterChip(
                            selected = state.config.intruderMaxAttempts == attempts,
                            onClick = { viewModel.setIntruderSelfie(true, attempts) },
                            label = { Text("$attempts attempts") }
                        )
                    }
                }
            }
        }

        // 4. Anti-Uninstall Protection Card
        SettingsSectionCard(title = "Storage and uninstall protection") {
            SettingToggleRow(
                title = "Protect app data and prevent removal",
                subtitle = "Device Admin helps prevent clearing VaultGuard data from Android Settings. Support varies by device.",
                checked = state.isDeviceAdminActive,
                onCheckedChange = { enable ->
                    if (enable) {
                        showDeviceAdminRationaleDialog = true
                    } else {
                        adminAction = AdminAction.DISABLE
                    }
                }
            )

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(modifier = Modifier.padding(bottom = 12.dp))

            OutlinedButton(
                onClick = { adminAction = AdminAction.UNINSTALL },
                shape = VaultPillShape,
                border = BorderStroke(1.dp, semantic.dangerRed.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = semantic.dangerRed
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteForever,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Disable Protection & Uninstall",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        // 5. OEM Battery Health Check Card
        Card(
            shape = VaultCardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                1.dp,
                if (state.oemHealth.isBatteryOptimizationDisabled) {
                    semantic.protectedGreen.copy(alpha = 0.45f)
                } else {
                    semantic.warningAmber.copy(alpha = 0.6f)
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.BatterySaver,
                        contentDescription = null,
                        tint = if (state.oemHealth.isBatteryOptimizationDisabled) {
                            semantic.protectedGreen
                        } else {
                            semantic.warningAmber
                        }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "OEM Survival Check • ${state.oemHealth.vendor.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (state.oemHealth.isBatteryOptimizationDisabled) {
                                "Battery Optimization Disabled (Healthy)"
                            } else {
                                "Action Recommended: Battery Optimization is active"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.oemHealth.isBatteryOptimizationDisabled) {
                                semantic.protectedGreen
                            } else {
                                semantic.warningAmber
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                state.oemHealth.checklistSteps.forEachIndexed { idx, step ->
                    Text(
                        text = "${idx + 1}. $step",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (!state.oemHealth.isBatteryOptimizationDisabled) {
                        Button(
                            onClick = {
                                onPrepareExternalNavigation()
                                runCatching {
                                    context.startActivity(viewModel.buildIgnoreBatteryOptimizationIntent())
                                }
                            },
                            shape = VaultPillShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Disable Optimization")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            onPrepareExternalNavigation()
                            runCatching {
                                context.startActivity(viewModel.buildOemBackgroundSettingsIntent())
                            }
                        },
                        shape = VaultPillShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (state.oemHealth.hasDirectOemSettingsScreen) "OEM Autostart"
                            else "App Battery Info"
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = VaultCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun ChangeCredentialDialog(
    onSavePin: (CharArray) -> Unit,
    onSavePattern: (List<Int>) -> Unit,
    onDismiss: () -> Unit
) {
    var method by remember { mutableStateOf(AuthMethod.PIN) }
    var pinLen by remember { mutableIntStateOf(4) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        shape = VaultDialogShape,
        title = { Text("Update Master Lock") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = method == AuthMethod.PIN && pinLen == 4,
                        onClick = { method = AuthMethod.PIN; pinLen = 4 },
                        label = { Text("4-PIN") }
                    )
                    FilterChip(
                        selected = method == AuthMethod.PIN && pinLen == 6,
                        onClick = { method = AuthMethod.PIN; pinLen = 6 },
                        label = { Text("6-PIN") }
                    )
                    FilterChip(
                        selected = method == AuthMethod.PATTERN,
                        onClick = { method = AuthMethod.PATTERN },
                        label = { Text("Pattern") }
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                if (method == AuthMethod.PATTERN) {
                    PatternPad(onPatternCompleted = onSavePattern)
                } else {
                    PinPad(
                        pinLength = pinLen,
                        resetKey = "change_$pinLen",
                        onPinCompleted = onSavePin
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun VerifyAdminActionDialog(
    action: AdminAction,
    authMethod: AuthMethod,
    pinLength: Int,
    shufflePinPad: Boolean,
    onVerifyPin: (CharArray, onError: () -> Unit) -> Unit,
    onVerifyPattern: (List<Int>, onError: () -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = VaultThemeExtras.semanticColors
    var errorToken by remember { mutableIntStateOf(0) }
    var hasError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        shape = VaultDialogShape,
        title = { Text(if (action == AdminAction.UNINSTALL) "Confirm uninstall" else "Turn off Device Admin?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (hasError) {
                        "Incorrect credential. No changes made."
                    } else if (action == AdminAction.DISABLE) {
                        "Verify your PIN or pattern to remove Device Admin protection. App locks will stay enabled."
                    } else {
                        "Verify your PIN or pattern to disable protection and open the Android uninstaller."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasError) semantic.dangerRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (authMethod == AuthMethod.PATTERN) {
                    PatternPad(
                        isError = hasError,
                        onPatternCompleted = { nodes ->
                            onVerifyPattern(nodes) {
                                hasError = true
                                errorToken++
                            }
                        }
                    )
                } else {
                    PinPad(
                        pinLength = pinLength,
                        shuffleDigits = shufflePinPad,
                        errorTriggerToken = errorToken,
                        resetKey = "uninstall_verify",
                        onPinCompleted = { pinChars ->
                            onVerifyPin(pinChars) {
                                hasError = true
                                errorToken++
                            }
                        }
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun copySensitive(context: Context, key: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText("VaultGuard Recovery Key", key)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    clipboard.setPrimaryClip(clip)
}
