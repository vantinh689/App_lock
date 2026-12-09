package com.kidguard.app.core.system.tamper

import android.os.SystemClock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the temporary 30-second authorized admin bypass token (`isAdminSessionUnlocked`)
 * using monotonic [SystemClock.elapsedRealtime] so wall-clock edits cannot extend access.
 */
@Singleton
class AntiTamperSessionManager constructor(
    private val elapsedRealtimeProvider: () -> Long
) {
    @Inject
    constructor() : this({ SystemClock.elapsedRealtime() })

    @Volatile
    private var unlockedUntilElapsedMs: Long = 0L

    val isAdminSessionUnlocked: Boolean
        get() = elapsedRealtimeProvider() < unlockedUntilElapsedMs

    fun unlockAdminSession(durationMs: Long = DEFAULT_UNLOCK_DURATION_MS) {
        unlockedUntilElapsedMs = elapsedRealtimeProvider() + durationMs.coerceAtLeast(1_000L)
    }

    fun revokeAdminSession() {
        unlockedUntilElapsedMs = 0L
    }

    companion object {
        const val DEFAULT_UNLOCK_DURATION_MS = 30_000L
    }
}
