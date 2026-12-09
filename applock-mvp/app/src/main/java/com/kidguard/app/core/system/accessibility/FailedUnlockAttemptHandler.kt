package com.kidguard.app.core.system.accessibility

/**
 * Decoupled hook invoked when a user fails PIN/Pattern authentication on the Lock Overlay.
 * Phase 4 binds CameraX IntruderSelfieManager to this contract when [consecutiveFailures]
 * reaches the configured threshold.
 */
interface FailedUnlockAttemptHandler {
    fun onFailedAttempt(
        targetPackageName: String,
        targetAppLabel: String,
        consecutiveFailures: Int,
        maxAllowedAttempts: Int,
        intruderSelfieEnabled: Boolean
    )
}

class NoOpFailedUnlockAttemptHandler : FailedUnlockAttemptHandler {
    override fun onFailedAttempt(
        targetPackageName: String,
        targetAppLabel: String,
        consecutiveFailures: Int,
        maxAllowedAttempts: Int,
        intruderSelfieEnabled: Boolean
    ) = Unit
}
