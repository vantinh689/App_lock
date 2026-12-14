package com.kidguard.app.ui.lockoverlay

import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.ui.components.OfflinePrivacyBadge
import com.kidguard.app.ui.components.PatternPad
import com.kidguard.app.ui.components.PinPad
import com.kidguard.app.ui.theme.VaultCardShape
import com.kidguard.app.ui.theme.VaultGuardTheme
import com.kidguard.app.ui.theme.VaultPillShape
import com.kidguard.app.ui.theme.VaultThemeExtras
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

data class LockOverlayUiState(
    val targetPackageName: String,
    val targetAppLabel: String,
    val appIcon: Drawable?,
    val authMethod: AuthMethod,
    val pinLength: Int,
    val shufflePinPad: Boolean,
    val showBiometricButton: Boolean,
    val showFakeCrashCover: Boolean,
    val isAntiTamperIntercept: Boolean = false,
    val customUnlockSessionKey: String? = null,
    val blockedLinkReason: String? = null,
    val isScreenRecordingDetected: Boolean = false,
    val failedAttempts: Int,
    val lockoutRemainingSeconds: Int = 0,
    val errorTriggerToken: Int
)

@Composable
fun LockOverlayScreen(
    state: LockOverlayUiState,
    onSubmitPin: (CharArray) -> Unit,
    onSubmitPattern: (List<Int>) -> Unit,
    onRequestBiometric: () -> Unit,
    onRevealFromFakeCrash: () -> Unit,
    onExitToHome: () -> Unit
) {
    if (state.showFakeCrashCover) {
        FakeCrashOverlay(
            appLabel = state.targetAppLabel,
            onSecretGestureUnlocked = onRevealFromFakeCrash,
            onDismissToHome = onExitToHome
        )
    } else {
        VaultGuardTheme(darkTheme = true) {
            RealAuthenticationSurface(
                state = state,
                onSubmitPin = onSubmitPin,
                onSubmitPattern = onSubmitPattern,
                onRequestBiometric = onRequestBiometric,
                onExitToHome = onExitToHome
            )
        }
    }
}

@Composable
private fun RealAuthenticationSurface(
    state: LockOverlayUiState,
    onSubmitPin: (CharArray) -> Unit,
    onSubmitPattern: (List<Int>) -> Unit,
    onRequestBiometric: () -> Unit,
    onExitToHome: () -> Unit
) {
    val view = LocalView.current
    val semantic = VaultThemeExtras.semanticColors
    val patternShake = remember { Animatable(0f) }
    var isPatternError by remember { mutableStateOf(false) }

    val iconBitmap = remember(state.targetPackageName, state.appIcon) {
        state.appIcon?.let { drawable ->
            runCatching { drawable.toBitmap(width = 128, height = 128).asImageBitmap() }.getOrNull()
        }
    }

    LaunchedEffect(state.errorTriggerToken) {
        if (state.errorTriggerToken > 0 && state.authMethod == AuthMethod.PATTERN) {
            isPatternError = true
            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
            for (target in listOf(-18f, 18f, -12f, 12f, -6f, 6f, 0f)) {
                patternShake.animateTo(target, animationSpec = tween(durationMillis = 40))
            }
            delay(320L)
            isPatternError = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        val wide = maxWidth >= 520.dp && maxWidth > maxHeight
        val compact = maxHeight < 400.dp || maxWidth < 280.dp
        val header: @Composable () -> Unit = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OfflinePrivacyBadge(
                        text = if (state.shufflePinPad && state.authMethod != AuthMethod.PATTERN) {
                            "VaultGuard • Shuffle Keypad"
                        } else {
                            "VaultGuard Protected"
                        }
                    )
                    TextButton(onClick = onExitToHome) {
                        Text(
                            text = "Exit",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (state.isScreenRecordingDetected) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = VaultPillShape,
                        color = semantic.dangerRedContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VideocamOff,
                                contentDescription = null,
                                tint = semantic.dangerRed,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Screen recording detected • Output masked by FLAG_SECURE",
                                style = MaterialTheme.typography.labelSmall,
                                color = semantic.onDangerRedContainer
                            )
                        }
                    }
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap,
                        contentDescription = state.targetAppLabel,
                        modifier = Modifier
                            .size(68.dp)
                            .clip(VaultCardShape)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(VaultCardShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = state.targetAppLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = when {
                        state.lockoutRemainingSeconds > 0 ->
                            "Locked out — try again in ${state.lockoutRemainingSeconds}s"
                        state.failedAttempts > 0 ->
                            "Wrong credential (${state.failedAttempts} failed)"
                        !state.blockedLinkReason.isNullOrBlank() ->
                            state.blockedLinkReason
                        state.isAntiTamperIntercept ->
                            "Anti-Tamper Shield • Verify owner to unlock Settings for 30s"
                        state.authMethod == AuthMethod.PATTERN ->
                            "Draw your unlock pattern"
                        else ->
                            "Enter your ${state.pinLength}-digit PIN"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (
                        state.failedAttempts > 0 ||
                        state.lockoutRemainingSeconds > 0 ||
                        !state.blockedLinkReason.isNullOrBlank()
                    ) {
                        semantic.dangerRed
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

        }
        val controls: @Composable () -> Unit = {
            if (state.authMethod == AuthMethod.PATTERN) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.offset { IntOffset(patternShake.value.roundToInt(), 0) }
                ) {
                    PatternPad(
                        isError = isPatternError || state.lockoutRemainingSeconds > 0,
                        enabled = state.lockoutRemainingSeconds <= 0,
                        onPatternCompleted = { nodes ->
                            if (nodes.size >= 4) onSubmitPattern(nodes)
                        }
                    )
                    if (state.showBiometricButton) {
                        Spacer(modifier = Modifier.height(16.dp))
                        IconButton(
                            onClick = onRequestBiometric,
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Fingerprint,
                                contentDescription = "Unlock with Biometrics",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }
            } else {
                PinPad(
                    compact = compact,
                    pinLength = state.pinLength,
                    shuffleDigits = state.shufflePinPad,
                    showBiometricButton = state.showBiometricButton,
                    isLockedOut = state.lockoutRemainingSeconds > 0,
                    errorTriggerToken = state.errorTriggerToken,
                    resetKey = state.targetPackageName,
                    onPinCompleted = onSubmitPin,
                    onBiometricClick = onRequestBiometric
                )
            }
        }

        if (wide) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) { header() }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) { controls() }
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                header()
                controls()
            }
        }
    }
}
