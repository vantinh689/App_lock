package com.kidguard.app.core.system.accessibility

import android.os.SystemClock
import com.kidguard.app.domain.model.RelockPolicy
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks ephemeral unlocked app sessions in memory using a monotonic clock ([SystemClock.elapsedRealtime])
 * so wall-clock tampering cannot bypass timeout re-lock policies.
 */
@Singleton
class UnlockSessionTracker constructor(
    private val elapsedRealtimeProvider: () -> Long
) {
    @Inject
    constructor() : this({ SystemClock.elapsedRealtime() })

    private data class SessionRecord(
        val unlockedAtElapsedMs: Long,
        val backgroundedAtElapsedMs: Long? = null
    )

    private val sessions = ConcurrentHashMap<String, SessionRecord>()

    @Volatile
    private var currentForegroundUnlockedPackage: String? = null

    fun grantUnlockSession(packageName: String) {
        val now = elapsedRealtimeProvider()
        sessions[packageName] = SessionRecord(
            unlockedAtElapsedMs = now,
            backgroundedAtElapsedMs = null
        )
        currentForegroundUnlockedPackage = packageName
    }

    /**
     * Evaluates whether [packageName] currently holds a valid unlock session under [policy].
     */
    fun isPackageCurrentlyUnlocked(
        packageName: String,
        policy: RelockPolicy,
        timeoutMinutes: Int
    ): Boolean {
        val record = sessions[packageName] ?: return false
        return when (policy) {
            RelockPolicy.IMMEDIATELY -> {
                record.backgroundedAtElapsedMs == null
            }

            RelockPolicy.ON_SCREEN_OFF -> {
                true
            }

            RelockPolicy.AFTER_TIMEOUT -> {
                val leftAt = record.backgroundedAtElapsedMs ?: return true
                val timeoutMs = timeoutMinutes.coerceAtLeast(1) * 60_000L
                val elapsedSinceLeft = elapsedRealtimeProvider() - leftAt
                if (elapsedSinceLeft >= timeoutMs) {
                    sessions.remove(packageName)
                    false
                } else {
                    // User returned within allowed timeout window; mark active in foreground again
                    sessions[packageName] = record.copy(backgroundedAtElapsedMs = null)
                    currentForegroundUnlockedPackage = packageName
                    true
                }
            }
        }
    }

    /**
     * Invoked when the user transitions to a new non-transient foreground package [newPackageName].
     */
    fun onForegroundAppChanged(newPackageName: String, policy: RelockPolicy) {
        val previous = currentForegroundUnlockedPackage
        if (previous != null && previous != newPackageName) {
            when (policy) {
                RelockPolicy.IMMEDIATELY -> {
                    sessions.remove(previous)
                }

                RelockPolicy.ON_SCREEN_OFF -> {
                    // Keep session alive until screen turns off
                }

                RelockPolicy.AFTER_TIMEOUT -> {
                    sessions.computeIfPresent(previous) { _, existing ->
                        if (existing.backgroundedAtElapsedMs == null) {
                            existing.copy(backgroundedAtElapsedMs = elapsedRealtimeProvider())
                        } else {
                            existing
                        }
                    }
                }
            }
        }
        currentForegroundUnlockedPackage = if (sessions.containsKey(newPackageName)) {
            newPackageName
        } else {
            null
        }
    }

    /**
     * Immediately revokes all active unlock sessions (called on screen off, device boot, or lock toggle).
     */
    fun revokeAllSessions() {
        sessions.clear()
        currentForegroundUnlockedPackage = null
    }

    fun revokePackageSession(packageName: String) {
        sessions.remove(packageName)
        if (currentForegroundUnlockedPackage == packageName) {
            currentForegroundUnlockedPackage = null
        }
    }
}
