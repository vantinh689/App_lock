package com.kidguard.app.core.system.accessibility

import com.kidguard.app.domain.model.RelockPolicy
import com.kidguard.app.domain.model.SecurityConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockSessionTrackerTest {
    @Test
    fun changedPolicyAndPauseClearBothAppAndWebSessions() {
        val tracker = UnlockSessionTracker { 100L }
        val original = SecurityConfig(relockPolicy = RelockPolicy.ON_SCREEN_OFF)
        for (next in listOf(
            original.copy(isMasterProtectionEnabled = false),
            original.copy(relockPolicy = RelockPolicy.IMMEDIATELY)
        )) {
            tracker.grantUnlockSession("app")
            tracker.grantUnlockSession("web:example.org", "browser")
            tracker.onPolicyChanged(original, next)
            assertFalse(tracker.isPackageCurrentlyUnlocked("app", next.relockPolicy, 1))
            assertFalse(tracker.isPackageCurrentlyUnlocked("web:example.org", next.relockPolicy, 1))
        }
    }

    @Test
    fun changingKidModeTimerDoesNotResetManualSessions() {
        val tracker = UnlockSessionTracker { 100L }
        tracker.grantUnlockSession("app")
        val active = SecurityConfig(kidModeEnabled = true)
        tracker.onPolicyChanged(active, active.copy(kidModeUntilEpochMillis = 12345L))
        assertTrue(tracker.isPackageCurrentlyUnlocked("app", active.relockPolicy, 1))
    }

    @Test
    fun splitAndPopupSessionsFollowVisibilityAcrossFocusAndRotation() {
        val tracker = UnlockSessionTracker { 100L }
        val policy = RelockPolicy.IMMEDIATELY
        tracker.grantUnlockSession("left")
        tracker.grantUnlockSession("popup")
        tracker.onVisibleAppsChanged(setOf("popup", "left"), policy)
        tracker.onVisibleAppsChanged(emptySet(), policy)
        tracker.onVisibleAppsChanged(setOf("left", "popup"), policy)
        assertTrue(tracker.isPackageCurrentlyUnlocked("left", policy, 1))
        assertTrue(tracker.isPackageCurrentlyUnlocked("popup", policy, 1))
        tracker.onVisibleAppsChanged(setOf("left"), policy)
        assertFalse(tracker.isPackageCurrentlyUnlocked("popup", policy, 1))
        assertTrue(tracker.isPackageCurrentlyUnlocked("left", policy, 1))
    }


    @Test
    fun `IMMEDIATELY policy revokes unlock as soon as foreground app changes`() {
        var fakeClockMs = 1_000L
        val tracker = UnlockSessionTracker(elapsedRealtimeProvider = { fakeClockMs })

        tracker.grantUnlockSession("com.whatsapp")
        assertTrue(tracker.isPackageCurrentlyUnlocked("com.whatsapp", RelockPolicy.IMMEDIATELY, 1))

        // Staying in same app keeps session alive
        tracker.onForegroundAppChanged("com.whatsapp", RelockPolicy.IMMEDIATELY)
        assertTrue(tracker.isPackageCurrentlyUnlocked("com.whatsapp", RelockPolicy.IMMEDIATELY, 1))

        // Switching to launcher revokes session immediately
        tracker.onForegroundAppChanged("com.sec.android.app.launcher", RelockPolicy.IMMEDIATELY)
        assertFalse(tracker.isPackageCurrentlyUnlocked("com.whatsapp", RelockPolicy.IMMEDIATELY, 1))
    }

    @Test
    fun `ON_SCREEN_OFF policy retains session across app switches until revokeAllSessions`() {
        var fakeClockMs = 5_000L
        val tracker = UnlockSessionTracker(elapsedRealtimeProvider = { fakeClockMs })

        tracker.grantUnlockSession("com.google.android.apps.photos")
        tracker.onForegroundAppChanged("com.sec.android.app.launcher", RelockPolicy.ON_SCREEN_OFF)
        fakeClockMs += 600_000L // 10 minutes later, screen still on

        assertTrue(
            tracker.isPackageCurrentlyUnlocked(
                "com.google.android.apps.photos",
                RelockPolicy.ON_SCREEN_OFF,
                timeoutMinutes = 1
            )
        )

        // Screen turns off -> revokes all sessions
        tracker.revokeAllSessions()
        assertFalse(
            tracker.isPackageCurrentlyUnlocked(
                "com.google.android.apps.photos",
                RelockPolicy.ON_SCREEN_OFF,
                timeoutMinutes = 1
            )
        )
    }

    @Test
    fun `AFTER_TIMEOUT policy allows return before timeout and re-locks once timeout expires`() {
        var fakeClockMs = 10_000L
        val tracker = UnlockSessionTracker(elapsedRealtimeProvider = { fakeClockMs })

        tracker.grantUnlockSession("com.android.settings")
        tracker.onForegroundAppChanged("com.sec.android.app.launcher", RelockPolicy.AFTER_TIMEOUT)

        // Return after 90 seconds under a 3-minute timeout -> still unlocked!
        fakeClockMs += 90_000L
        assertTrue(
            tracker.isPackageCurrentlyUnlocked(
                "com.android.settings",
                RelockPolicy.AFTER_TIMEOUT,
                timeoutMinutes = 3
            )
        )

        // Leave again, wait full 3 minutes -> must re-lock!
        tracker.onForegroundAppChanged("com.sec.android.app.launcher", RelockPolicy.AFTER_TIMEOUT)
        fakeClockMs += 180_000L
        assertFalse(
            tracker.isPackageCurrentlyUnlocked(
                "com.android.settings",
                RelockPolicy.AFTER_TIMEOUT,
                timeoutMinutes = 3
            )
        )
    }
}
