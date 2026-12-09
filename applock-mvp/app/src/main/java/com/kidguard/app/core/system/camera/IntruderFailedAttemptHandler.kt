package com.kidguard.app.core.system.camera

import com.kidguard.app.core.system.accessibility.FailedUnlockAttemptHandler
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Triggers silent CameraX front-camera intruder capture whenever consecutive failed
 * authentication attempts reach a multiple of the user-configured threshold (default 3).
 */
@Singleton
class IntruderFailedAttemptHandler @Inject constructor(
    private val intruderSelfieManager: IntruderSelfieManager
) : FailedUnlockAttemptHandler {

    override fun onFailedAttempt(
        targetPackageName: String,
        targetAppLabel: String,
        consecutiveFailures: Int,
        maxAllowedAttempts: Int,
        intruderSelfieEnabled: Boolean
    ) {
        if (!intruderSelfieEnabled) return
        val threshold = maxAllowedAttempts.coerceAtLeast(1)
        if (consecutiveFailures >= threshold && consecutiveFailures % threshold == 0) {
            intruderSelfieManager.triggerSilentCaptureAsync(
                targetPackageName = targetPackageName,
                targetAppLabel = targetAppLabel,
                failedAttemptsCount = consecutiveFailures
            )
        }
    }
}
