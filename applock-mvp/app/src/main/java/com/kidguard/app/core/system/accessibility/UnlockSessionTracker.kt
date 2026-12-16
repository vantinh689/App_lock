package com.kidguard.app.core.system.accessibility

import android.os.SystemClock
import com.kidguard.app.domain.model.RelockPolicy
import com.kidguard.app.domain.model.SecurityConfig
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks ephemeral unlocked app & web-link sessions in memory using a monotonic clock
 * ([SystemClock.elapsedRealtime]) so wall-clock tampering cannot bypass timeout re-lock policies.
 */
@Singleton
class UnlockSessionTracker constructor(
    private val elapsedRealtimeProvider: () -> Long
) {
    @Inject
    constructor() : this({ SystemClock.elapsedRealtime() })

    private data class SessionRecord(
        val hostPackageName: String,
        val unlockedAtElapsedMs: Long,
        val backgroundedAtElapsedMs: Long? = null
    )

    private val sessions = ConcurrentHashMap<String, SessionRecord>()

    fun grantUnlockSession(
        sessionKey: String,
        hostPackageName: String = sessionKey
    ) {
        val now = elapsedRealtimeProvider()
        sessions[sessionKey] = SessionRecord(
            hostPackageName = hostPackageName,
            unlockedAtElapsedMs = now,
            backgroundedAtElapsedMs = null
        )
    }

    /**
     * Evaluates whether [sessionKey] (a packageName or `"web:<rule>"`) currently holds
     * a valid unlock session under [policy].
     */
    fun isPackageCurrentlyUnlocked(
        sessionKey: String,
        policy: RelockPolicy,
        timeoutMinutes: Int
    ): Boolean {
        val record = sessions[sessionKey] ?: return false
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
                    sessions.remove(sessionKey)
                    false
                } else {
                    sessions[sessionKey] = record.copy(backgroundedAtElapsedMs = null)
                    true
                }
            }
        }
    }

    /**
     * Invoked when the user transitions to a new non-transient foreground package [newPackageName].
     */
    fun onForegroundAppChanged(newPackageName: String, policy: RelockPolicy) {
        onVisibleAppsChanged(setOf(newPackageName), policy)
    }

    // Focus can move between panes without either app leaving the screen.
    fun onVisibleAppsChanged(visiblePackages: Set<String>, policy: RelockPolicy) {
        if (visiblePackages.isEmpty()) return
        val now = elapsedRealtimeProvider()
        for ((key, record) in sessions.entries) {
            if (record.hostPackageName !in visiblePackages) {
                when (policy) {
                    RelockPolicy.IMMEDIATELY -> {
                        if (record.backgroundedAtElapsedMs == null) {
                            sessions.remove(key)
                        }
                    }

                    RelockPolicy.ON_SCREEN_OFF -> {
                        // Keep session alive until screen turns off
                    }

                    RelockPolicy.AFTER_TIMEOUT -> {
                        if (record.backgroundedAtElapsedMs == null) {
                            sessions[key] = record.copy(backgroundedAtElapsedMs = now)
                        }
                    }
                }
            } else if (record.backgroundedAtElapsedMs != null && policy == RelockPolicy.ON_SCREEN_OFF) {
                sessions[key] = record.copy(backgroundedAtElapsedMs = null)
            }
        }
    }

    /**
     * Immediately revokes all active unlock sessions (called on screen off, Strict Recents, or boot).
     */
    fun revokeAllSessions() {
        sessions.clear()
    }

    fun onPolicyChanged(previous: SecurityConfig, current: SecurityConfig) {
        // A grant issued under a different policy must not bypass a fresh lock.
        if (previous.isMasterProtectionEnabled != current.isMasterProtectionEnabled ||
            previous.relockPolicy != current.relockPolicy ||
            previous.relockTimeoutMinutes != current.relockTimeoutMinutes ||
            previous.authMethod != current.authMethod
        ) {
            revokeAllSessions()
        }
    }

    fun revokePackageSession(sessionKey: String) {
        sessions.remove(sessionKey)
    }
}
