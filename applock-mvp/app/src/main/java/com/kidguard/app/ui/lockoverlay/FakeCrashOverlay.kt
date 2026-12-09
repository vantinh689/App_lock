package com.kidguard.app.ui.lockoverlay

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pixel-accurate replica of native Android's `AppErrorDialog` ("<App Name> keeps stopping").
 *
 * Stealth Anti-Snooper Behavior:
 * - Opaque backdrop completely hides the protected app underneath.
 * - Adapts automatically to the OS light/dark system theme so it blends natively with Android.
 * - Short tap on "App info" or "Close app" exits cleanly to the Home Launcher.
 * - Secret unlock gesture: continuously holding "Close app" for [SECRET_HOLD_DURATION_MS] (2.0s)
 *   triggers subtle haptic confirmation and reveals the real authentication overlay.
 */
@Composable
fun FakeCrashOverlay(
    appLabel: String,
    onSecretGestureUnlocked: () -> Unit,
    onDismissToHome: () -> Unit,
    isDarkSystemTheme: Boolean = isSystemInDarkTheme()
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val dialogContainerColor = if (isDarkSystemTheme) Color(0xFF2B2930) else Color(0xFFF3EDF7)
    val titleTextColor = if (isDarkSystemTheme) Color(0xFFE6E0E9) else Color(0xFF1D1B20)
    val actionTextColor = if (isDarkSystemTheme) Color(0xFFE6E0E9) else Color(0xFF1D1B20)
    val actionIconColor = if (isDarkSystemTheme) Color(0xFFCAC4D0) else Color(0xFF49454F)
    val dividerColor = if (isDarkSystemTheme) Color(0xFF49454F).copy(alpha = 0.45f) else Color(0xFFCAC4D0).copy(alpha = 0.55f)
    // Solid base prevents any pixel of the protected target app from showing behind the scrim
    val backdropColor = if (isDarkSystemTheme) Color(0xFF09090B) else Color(0xFF141416)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backdropColor)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = dialogContainerColor,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 360.dp)
        ) {
            Column(
                modifier = Modifier.padding(top = 24.dp, bottom = 14.dp)
            ) {
                Text(
                    text = "$appLabel keeps stopping",
                    color = titleTextColor,
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )

                Spacer(modifier = Modifier.height(18.dp))
                HorizontalDivider(color = dividerColor, thickness = 0.8.dp)
                Spacer(modifier = Modifier.height(6.dp))

                // Action 1: "App info" -> harmlessly dismisses to Home Launcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onDismissToHome)
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = actionIconColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = "App info",
                        color = actionTextColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                // Action 2: "Close app" -> short tap exits to Home; 2-second continuous hold reveals Lock Screen
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .pointerInput(appLabel) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var secretTriggered = false
                                val holdJob: Job = scope.launch {
                                    delay(SECRET_HOLD_DURATION_MS)
                                    secretTriggered = true
                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    onSecretGestureUnlocked()
                                }
                                val upEvent = waitForUpOrCancellation()
                                holdJob.cancel()
                                if (upEvent != null && !secretTriggered) {
                                    onDismissToHome()
                                }
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = null,
                            tint = actionIconColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = "Close app",
                            color = actionTextColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

private const val SECRET_HOLD_DURATION_MS = 2_000L
