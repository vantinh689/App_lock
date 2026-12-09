package com.kidguard.app.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TimeWindowAndQuotaTest {

    @Before
    fun setUp() {
        UnlockSessionManager.onSessionChanged = null
        UnlockSessionManager.lockAllNow()
    }

    @After
    fun tearDown() {
        UnlockSessionManager.onSessionChanged = null
        UnlockSessionManager.lockAllNow()
    }

    @Test
    fun bedtimeWindow_handlesSameDayAndOvernightBoundaries() {
        // Same-day nap schedule: 12:00 -> 14:00
        assertFalse(TimeAndQuotaPolicy.isWithinBedtime(true, 11, 59, 12, 0, 14, 0))
        assertTrue(TimeAndQuotaPolicy.isWithinBedtime(true, 12, 0, 12, 0, 14, 0))
        assertTrue(TimeAndQuotaPolicy.isWithinBedtime(true, 13, 59, 12, 0, 14, 0))
        assertFalse(TimeAndQuotaPolicy.isWithinBedtime(true, 14, 0, 12, 0, 14, 0))

        // Overnight sleep schedule: 21:00 -> 07:00
        assertFalse(TimeAndQuotaPolicy.isWithinBedtime(true, 20, 59, 21, 0, 7, 0))
        assertTrue(TimeAndQuotaPolicy.isWithinBedtime(true, 21, 0, 21, 0, 7, 0))
        assertTrue(TimeAndQuotaPolicy.isWithinBedtime(true, 23, 59, 21, 0, 7, 0))
        assertTrue(TimeAndQuotaPolicy.isWithinBedtime(true, 0, 0, 21, 0, 7, 0))
        assertTrue(TimeAndQuotaPolicy.isWithinBedtime(true, 6, 59, 21, 0, 7, 0))
        assertFalse(TimeAndQuotaPolicy.isWithinBedtime(true, 7, 0, 21, 0, 7, 0))

        // Disabled schedule never blocks
        assertFalse(TimeAndQuotaPolicy.isWithinBedtime(false, 22, 30, 21, 0, 7, 0))
    }

    @Test
    fun dailyQuota_enforcesEntertainmentLimit_whileExemptingStudyAndSystemApps() {
        val exempt = setOf("com.android.launcher3", "com.android.settings", "com.kidguard.app")
        val study = setOf("com.duolingo", "vn.edu.vioedu.student")

        val usageMs = mapOf(
            "com.google.android.youtube" to 35 * 60_000L,
            "com.android.chrome" to 25 * 60_000L,
            "com.duolingo" to 90 * 60_000L,
            "com.android.launcher3" to 40 * 60_000L
        )

        // Study & launcher usage excluded -> monitored entertainment is 35 + 25 = 60 minutes
        assertEquals(
            60L,
            TimeAndQuotaPolicy.computeMonitoredUsageMinutes(usageMs, exempt, study)
        )

        // Quota = 0 (off) never blocks
        assertFalse(
            TimeAndQuotaPolicy.isDailyQuotaExceeded(
                quotaMinutes = 0,
                candidatePkg = "com.google.android.youtube",
                usageMsByPkg = usageMs,
                exemptPackages = exempt,
                studyAllowedPackages = study
            )
        )

        // Quota = 60 blocks entertainment app at 60m with exact Vietnamese reason
        assertTrue(
            TimeAndQuotaPolicy.isDailyQuotaExceeded(
                quotaMinutes = 60,
                candidatePkg = "com.google.android.youtube",
                usageMsByPkg = usageMs,
                exemptPackages = exempt,
                studyAllowedPackages = study
            )
        )
        assertEquals(
            "Đã hết hạn mức 60 phút hôm nay",
            TimeAndQuotaPolicy.formatQuotaExceededReason(60)
        )

        // Study apps and system/exempt apps remain accessible even after quota is exceeded
        assertFalse(
            TimeAndQuotaPolicy.isDailyQuotaExceeded(
                quotaMinutes = 60,
                candidatePkg = "com.duolingo",
                usageMsByPkg = usageMs,
                exemptPackages = exempt,
                studyAllowedPackages = study
            )
        )
        assertFalse(
            TimeAndQuotaPolicy.isDailyQuotaExceeded(
                quotaMinutes = 60,
                candidatePkg = "com.android.launcher3",
                usageMsByPkg = usageMs,
                exemptPackages = exempt,
                studyAllowedPackages = study
            )
        )

        // Quota = 90 does not block when monitored usage is 60m
        assertFalse(
            TimeAndQuotaPolicy.isDailyQuotaExceeded(
                quotaMinutes = 90,
                candidatePkg = "com.google.android.youtube",
                usageMsByPkg = usageMs,
                exemptPackages = exempt,
                studyAllowedPackages = study
            )
        )
    }

    @Test
    fun unlockSessionManager_tracksMonotonicExpiryAndScreenOffCorrectly() {
        val baseElapsed = 10_000L
        UnlockSessionManager.grantTemporaryUnlock("com.google.android.youtube", 5, nowElapsed = baseElapsed)
        UnlockSessionManager.grantTemporaryUnlock("com.android.chrome", 15, nowElapsed = baseElapsed)
        UnlockSessionManager.grantTemporaryUnlock("com.zhiliaoapp.musically", 0, nowElapsed = baseElapsed)

        assertEquals(3, UnlockSessionManager.activeUnlockCount(nowElapsed = baseElapsed))
        assertEquals(5 * 60_000L, UnlockSessionManager.nextTimedExpiryDelayMs(nowElapsed = baseElapsed))

        // Screen off clears ONLY duration=0 (UNTIL_SCREEN_OFF) while keeping 5m and 15m timed sessions
        UnlockSessionManager.onScreenOff()
        assertFalse(UnlockSessionManager.isTemporarilyUnlocked("com.zhiliaoapp.musically", nowElapsed = baseElapsed + 1_000L))
        assertTrue(UnlockSessionManager.isTemporarilyUnlocked("com.google.android.youtube", nowElapsed = baseElapsed + 5 * 60_000L - 1L))
        assertTrue(UnlockSessionManager.isTemporarilyUnlocked("com.android.chrome", nowElapsed = baseElapsed + 5 * 60_000L - 1L))

        // Exact 5m expiry boundary
        val atFiveMin = baseElapsed + 5 * 60_000L
        assertFalse(UnlockSessionManager.isTemporarilyUnlocked("com.google.android.youtube", nowElapsed = atFiveMin))
        assertTrue(UnlockSessionManager.isTemporarilyUnlocked("com.android.chrome", nowElapsed = atFiveMin))
        assertEquals(10 * 60_000L, UnlockSessionManager.nextTimedExpiryDelayMs(nowElapsed = atFiveMin))

        // After 15m, no timed sessions remain
        val atFifteenMin = baseElapsed + 15 * 60_000L
        assertFalse(UnlockSessionManager.isTemporarilyUnlocked("com.android.chrome", nowElapsed = atFifteenMin))
        assertNull(UnlockSessionManager.nextTimedExpiryDelayMs(nowElapsed = atFifteenMin))
        assertEquals(0, UnlockSessionManager.activeUnlockCount(nowElapsed = atFifteenMin))
    }

    @Test
    fun parentAuthSession_grantsAndRevokesCleanly() {
        ParentAuthSession.revoke()
        assertFalse(ParentAuthSession.isAuthenticated)

        ParentAuthSession.grant()
        assertTrue(ParentAuthSession.isAuthenticated)

        ParentAuthSession.revoke()
        assertFalse(ParentAuthSession.isAuthenticated)
    }
}
