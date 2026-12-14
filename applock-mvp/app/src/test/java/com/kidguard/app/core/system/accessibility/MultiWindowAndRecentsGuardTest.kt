package com.kidguard.app.core.system.accessibility

import com.kidguard.app.domain.model.LockedApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiWindowAndRecentsGuardTest {
    @Test
    fun eachVisibleAppNeedsItsOwnSessionEvenWhenWindowOrderChanges() {
        val tracker = UnlockSessionTracker { 0L }
        val policy = com.kidguard.app.domain.model.RelockPolicy.IMMEDIATELY
        fun prompt(vararg visible: String) = MultiWindowAndRecentsGuard.findUnauthorizedLockedWindow(
            visible.toList(), "self", { LockedApp(it, it, true) },
            { tracker.isPackageCurrentlyUnlocked(it, policy, 1) }
        )?.packageName

        assertEquals("popup", prompt("popup"))
        tracker.grantUnlockSession("popup")
        assertEquals("pane", prompt("self", "popup", "pane"))
        tracker.grantUnlockSession("pane")
        assertNull(prompt("pane", "popup"))
        tracker.onVisibleAppsChanged(setOf("pane"), policy)
        assertEquals("popup", prompt("pane", "popup"))
    }


    @Test
    fun `detects locked app visible in Split-Screen or Freeform alongside unlocked app`() {
        val whatsappLocked = LockedApp(
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            isLocked = true
        )
        val lockedMap = mapOf("com.whatsapp" to whatsappLocked)
        val unlockedSessions = mutableSetOf<String>()

        // Top pane: Calculator (unlocked), Bottom pane: WhatsApp (locked) -> MUST return WhatsApp
        val detected = MultiWindowAndRecentsGuard.findUnauthorizedLockedWindow(
            visibleApplicationPackages = listOf(
                "com.sec.android.app.popupcalculator",
                "com.whatsapp"
            ),
            ownPackageName = "com.kidguard.app",
            lookupLockedApp = { lockedMap[it] },
            isPackageUnlocked = { it in unlockedSessions }
        )
        assertEquals("com.whatsapp", detected?.packageName)

        // Once owner unlocks WhatsApp, both Split-Screen panes are allowed
        unlockedSessions.add("com.whatsapp")
        val afterUnlock = MultiWindowAndRecentsGuard.findUnauthorizedLockedWindow(
            visibleApplicationPackages = listOf(
                "com.sec.android.app.popupcalculator",
                "com.whatsapp"
            ),
            ownPackageName = "com.kidguard.app",
            lookupLockedApp = { lockedMap[it] },
            isPackageUnlocked = { it in unlockedSessions }
        )
        assertNull(afterUnlock)
    }

    @Test
    fun `detects SystemUI and OEM Launcher Recents Overview transitions accurately`() {
        // AOSP SystemUI RecentsActivity
        assertTrue(
            MultiWindowAndRecentsGuard.isRecentsOrOverviewEvent(
                packageName = "com.android.systemui",
                className = "com.android.systemui.recents.RecentsActivity",
                eventTexts = emptyList(),
                contentDescription = null
            )
        )

        // Samsung One UI Launcher Recents via content description / event text
        assertTrue(
            MultiWindowAndRecentsGuard.isRecentsOrOverviewEvent(
                packageName = "com.sec.android.app.launcher",
                className = "com.android.quickstep.RecentsActivity",
                eventTexts = listOf("Recent apps"),
                contentDescription = "Recent apps"
            )
        )

        // Normal Home Launcher transition must NOT trigger Recents detector
        assertFalse(
            MultiWindowAndRecentsGuard.isRecentsOrOverviewEvent(
                packageName = "com.sec.android.app.launcher",
                className = "com.sec.android.app.launcher.activities.LauncherActivity",
                eventTexts = listOf("Home screen"),
                contentDescription = null
            )
        )

        // SystemUI Notification Shade / Volume HUD must NOT trigger Recents detector
        assertFalse(
            MultiWindowAndRecentsGuard.isRecentsOrOverviewEvent(
                packageName = "com.android.systemui",
                className = "android.widget.FrameLayout",
                eventTexts = listOf("Notifications"),
                contentDescription = null
            )
        )
    }
}
