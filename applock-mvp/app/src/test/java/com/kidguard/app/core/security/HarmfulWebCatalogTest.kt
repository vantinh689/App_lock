package com.kidguard.app.core.security

import com.kidguard.app.core.system.SystemProtectionPackages
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HarmfulWebCatalogTest {

    @Test
    fun `detects all TikTok package variants and blocks TikTok web links independently`() {
        assertTrue(SystemProtectionPackages.isTikTokPackage("com.zhiliaoapp.musically"))
        assertTrue(SystemProtectionPackages.isTikTokPackage("com.zhiliaoapp.musically.go"))
        assertTrue(SystemProtectionPackages.isTikTokPackage("com.ss.android.ugc.trill"))
        assertFalse(SystemProtectionPackages.isTikTokPackage("com.whatsapp"))

        assertNotNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://vt.tiktok.com/ZSN999",
                includeHarmfulFilter = false,
                includeShortVideoWebFeeds = false,
                includeTikTokWebFeeds = true
            )
        )
        assertNotNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://www.tiktokv.com/share/video/123",
                includeHarmfulFilter = false,
                includeShortVideoWebFeeds = false,
                includeTikTokWebFeeds = true
            )
        )
    }

    @Test
    fun `blocks explicit domains, gambling, sideload apk portals, and short video feeds in Kid Mode`() {
        assertNotNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://www.pornhub.com/video",
                includeHarmfulFilter = true,
                includeShortVideoWebFeeds = true
            )
        )
        assertNotNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://example-gambling.bet/live",
                includeHarmfulFilter = true,
                includeShortVideoWebFeeds = true
            )
        )
        assertNotNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://apkpure.com/roblox-mod/com.roblox.client",
                includeHarmfulFilter = true,
                includeShortVideoWebFeeds = true
            )
        )
        assertNotNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://www.tiktok.com/@creator/video/123",
                includeHarmfulFilter = true,
                includeShortVideoWebFeeds = true
            )
        )
        assertNotNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://m.youtube.com/shorts/xyz",
                includeHarmfulFilter = true,
                includeShortVideoWebFeeds = true
            )
        )
        assertNotNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://www.facebook.com/reel/555123",
                includeHarmfulFilter = true,
                includeShortVideoWebFeeds = true
            )
        )
    }

    @Test
    fun `allows safe educational and regular video pages without false positives`() {
        assertNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://www.khanacademy.org/math",
                includeHarmfulFilter = true,
                includeShortVideoWebFeeds = true
            )
        )
        assertNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://en.wikipedia.org/wiki/Camera",
                includeHarmfulFilter = true,
                includeShortVideoWebFeeds = true
            )
        )
        assertNull(
            HarmfulWebCatalog.findMatchedHarmfulRule(
                rawUrlOrText = "https://www.youtube.com/watch?v=edu123",
                includeHarmfulFilter = true,
                includeShortVideoWebFeeds = true
            )
        )
    }
}
