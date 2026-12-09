package com.kidguard.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainMatcherTest {

    private val defaultBlocked = setOf(
        "youtube.com",
        "youtu.be",
        "youtube-nocookie.com",
        "tiktok.com",
        "facebook.com",
        "fb.watch"
    )

    @Test
    fun matchesRootDomainsSubdomainsShortLinksAndCustomTabUrls() {
        assertEquals(
            "youtube.com",
            DomainMatcher.findMatchedBlockedDomain("https://youtube.com", defaultBlocked)
        )
        assertEquals(
            "youtube.com",
            DomainMatcher.findMatchedBlockedDomain("https://m.youtube.com/watch?v=abc123", defaultBlocked)
        )
        assertEquals(
            "youtube.com",
            DomainMatcher.findMatchedBlockedDomain("youtube.com/shorts/xyz987", defaultBlocked)
        )
        assertEquals(
            "youtu.be",
            DomainMatcher.findMatchedBlockedDomain("https://youtu.be/xyz", defaultBlocked)
        )
        assertEquals(
            "tiktok.com",
            DomainMatcher.findMatchedBlockedDomain("https://vt.tiktok.com/@user/video/1", defaultBlocked)
        )
        assertEquals(
            "fb.watch",
            DomainMatcher.findMatchedBlockedDomain("fb.watch/12345/", defaultBlocked)
        )
    }

    @Test
    fun ignoresSafeStudyDomainsAndSubstringLookalikes() {
        assertNull(DomainMatcher.findMatchedBlockedDomain("https://www.duolingo.com/learn", defaultBlocked))
        assertNull(DomainMatcher.findMatchedBlockedDomain("https://vio.edu.vn/bai-hoc", defaultBlocked))
        assertNull(DomainMatcher.findMatchedBlockedDomain("https://notyoutube.com/watch", defaultBlocked))
        assertNull(DomainMatcher.findMatchedBlockedDomain("https://safe-tiktok.org", defaultBlocked))
        assertNull(DomainMatcher.findMatchedBlockedDomain("https://youtube.com.safe-school.edu.vn", defaultBlocked))
    }

    @Test
    fun looksLikeUrlOrDomain_distinguishesUrlsFromPlainChatAndEmails() {
        assertTrue(DomainMatcher.looksLikeUrlOrDomain("m.youtube.com/watch?v=1"))
        assertTrue(DomainMatcher.looksLikeUrlOrDomain("https://vt.tiktok.com/ZS123/"))
        assertFalse(DomainMatcher.looksLikeUrlOrDomain("Hôm nay con học bài rất ngoan nhé!"))
        assertFalse(DomainMatcher.looksLikeUrlOrDomain("Liên hệ cô giáo qua parent@youtube.com"))
    }
}
