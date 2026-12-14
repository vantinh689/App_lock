package com.kidguard.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kidguard.app.ui.theme.VaultThemeExtras
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Reusable tactile Material 3 PIN Pad with animated press scale, optional anti-shoulder-surfing
 * shuffled digit layout, shake + haptic error feedback, and prominent Biometric unlock trigger.
 */
@Composable
fun PinPad(
    pinLength: Int,
    shuffleDigits: Boolean = false,
    showBiometricButton: Boolean = false,
    isLockedOut: Boolean = false,
    errorTriggerToken: Int = 0,
    resetKey: Any = Unit,
    onPinCompleted: (CharArray) -> Unit,
    onBiometricClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val keySize = if (compact) 48.dp else 72.dp
    val view = LocalView.current
    val semantic = VaultThemeExtras.semanticColors
    val shakeOffset = remember { Animatable(0f) }
    val enteredDigits = remember(resetKey, pinLength) { mutableStateListOf<Char>() }
    var isErrorFlash by remember { mutableStateOf(false) }

    val keypadDigits = remember(resetKey, shuffleDigits) {
        val standard = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '0')
        if (shuffleDigits) standard.shuffled() else standard
    }

    LaunchedEffect(errorTriggerToken) {
        if (errorTriggerToken > 0) {
            enteredDigits.clear()
            isErrorFlash = true
            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
            val offsets = listOf(-20f, 20f, -14f, 14f, -7f, 7f, 0f)
            for (target in offsets) {
                shakeOffset.animateTo(target, animationSpec = tween(durationMillis = 40))
            }
            delay(320L)
            isErrorFlash = false
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // PIN Indicator Dots
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                .padding(vertical = if (compact) 4.dp else 16.dp)
        ) {
            repeat(pinLength) { index ->
                val isFilled = index < enteredDigits.size
                val dotColor = when {
                    isErrorFlash || isLockedOut -> semantic.dangerRed
                    isFilled -> MaterialTheme.colorScheme.primary
                    else -> Color.Transparent
                }
                val borderColor = when {
                    isErrorFlash || isLockedOut -> semantic.dangerRed
                    isFilled -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                }

                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                        .border(width = 1.6.dp, color = borderColor, shape = CircleShape)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 3x4 Tactile Digit Grid
        val rows = listOf(
            keypadDigits.subList(0, 3),
            keypadDigits.subList(3, 6),
            keypadDigits.subList(6, 9)
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            for (row in rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    for (digit in row) {
                        TactileDigitKey(
                            keySize = keySize,
                            label = digit.toString(),
                            enabled = !isLockedOut,
                            onClick = {
                                if (!isLockedOut && enteredDigits.size < pinLength) {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    enteredDigits.add(digit)
                                    if (enteredDigits.size == pinLength) {
                                        val pinBuffer = CharArray(enteredDigits.size) { enteredDigits[it] }
                                        enteredDigits.clear()
                                        onPinCompleted(pinBuffer)
                                    }
                                }
                            }
                        )
                    }
                }
            }

            // Bottom Row: Biometric | Last Digit | Backspace
            Row(
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showBiometricButton && onBiometricClick != null) {
                    TactileIconKey(
                        keySize = keySize,
                        isAccent = true,
                        onClick = onBiometricClick
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fingerprint,
                            contentDescription = "Unlock with Biometrics",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(keySize))
                }

                val lastDigit = keypadDigits[9]
                TactileDigitKey(
                    keySize = keySize,
                    label = lastDigit.toString(),
                    enabled = !isLockedOut,
                    onClick = {
                        if (!isLockedOut && enteredDigits.size < pinLength) {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            enteredDigits.add(lastDigit)
                            if (enteredDigits.size == pinLength) {
                                val pinBuffer = CharArray(enteredDigits.size) { enteredDigits[it] }
                                enteredDigits.clear()
                                onPinCompleted(pinBuffer)
                            }
                        }
                    }
                )

                TactileIconKey(
                    keySize = keySize,
                    isAccent = false,
                    onClick = {
                        if (enteredDigits.isNotEmpty()) {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            enteredDigits.removeAt(enteredDigits.lastIndex)
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Backspace,
                        contentDescription = "Backspace",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TactileDigitKey(
    keySize: androidx.compose.ui.unit.Dp,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.91f else 1f,
        animationSpec = tween(durationMillis = 85),
        label = "key_press_scale"
    )

    Box(
        modifier = Modifier
            .size(keySize)
            .scale(scale)
            .clip(CircleShape)
            .background(
                if (isPressed && enabled) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            ),
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            }
        )
    }
}

@Composable
private fun TactileIconKey(
    keySize: androidx.compose.ui.unit.Dp,
    isAccent: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.91f else 1f,
        animationSpec = tween(durationMillis = 85),
        label = "icon_key_scale"
    )

    Box(
        modifier = Modifier
            .size(keySize)
            .scale(scale)
            .clip(CircleShape)
            .background(
                when {
                    isPressed -> MaterialTheme.colorScheme.primaryContainer
                    isAccent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else -> Color.Transparent
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
