package com.kidguard.app.core.system

import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.model.SecurityConfig
import org.junit.Assert.*
import org.junit.Test

class KidModePolicyTest {
    @Test fun webSummaryShowsOnlySelectedRules() {
        val none = on.copy(kidModeBlockTikTok = false, kidModeBlockShortVideos = false, kidModeBlockHarmfulWeb = false)
        assertTrue(off.kidModeWebRules().isEmpty())
        assertTrue(none.kidModeWebRules().isEmpty())
        assertFalse("tiktok.com" in none.copy(kidModeBlockShortVideos = true).kidModeWebRules())
        assertTrue("tiktok.com" in none.copy(kidModeBlockTikTok = true).kidModeWebRules())
    }


    private val on = SecurityConfig(kidModeEnabled = true)
    private val off = on.copy(kidModeEnabled = false)

    @Test fun manualLocksAlwaysWinAndTemporaryLocksExpire() {
        for (pkg in listOf("com.android.vending", "com.kwai.video", "com.zhiliaoapp.musically", "example.game")) {
            val category = if (pkg == "example.game") AppCategory.GAMES else AppCategory.OTHER
            val manual = LockedApp(pkg, "Custom", true, fakeCrashEnabled = true, category = category)
            assertSame(manual, on.effectiveLock(pkg, manual, category, null))
            assertSame(manual, off.effectiveLock(pkg, manual, category, null))
            assertTrue(on.effectiveLock(pkg, null, category, null)?.isLocked == true)
            assertNull(off.effectiveLock(pkg, null, category, null))
        }
    }

    @Test fun newGameUsesLatestClassificationWithoutSavedLock() {
        assertNull(on.kidModeCategory("new.app", null))
        assertEquals(AppCategory.GAMES, on.kidModeCategory("new.app", AppCategory.GAMES))
        assertNull(on.copy(kidModeLockGames = false).kidModeCategory("new.app", AppCategory.GAMES))
    }

    @Test fun optionsAreIndependent() {
        val config = on.copy(kidModeBlockTikTok = false, kidModeBlockAppInstalls = false)
        assertNull(config.kidModeCategory("com.zhiliaoapp.musically", null))
        assertNull(config.kidModeCategory("com.android.vending", null))
        assertNotNull(config.kidModeCategory("com.kwai.video", null))
    }
}
