package com.kidguard.app.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebLinkMatcherTest {

    @Test
    fun `normalizes domains, subdomains, schemes, and paths cleanly`() {
        assertEquals("tiktok.com", WebLinkMatcher.normalizeRuleEntry("https://www.tiktok.com/"))
        assertEquals("facebook.com/reel", WebLinkMatcher.normalizeRuleEntry("https://m.facebook.com/reel/"))
        assertEquals("youtube.com/shorts", WebLinkMatcher.normalizeRuleEntry("YOUTUBE.COM/shorts/"))
        assertEquals("x.com", WebLinkMatcher.normalizeRuleEntry("*.x.com"))
        assertEquals("", WebLinkMatcher.normalizeRuleEntry("not a domain"))
    }

    @Test
    fun `matches subdomains and exact path boundaries without false positives`() {
        val rules = setOf("tiktok.com", "youtube.com/shorts", "facebook.com/reel")

        assertEquals("tiktok.com", WebLinkMatcher.findMatchedRule("https://vm.tiktok.com/ZSN123", rules))
        assertEquals("youtube.com/shorts", WebLinkMatcher.findMatchedRule("m.youtube.com/shorts/abc123", rules))
        assertEquals("facebook.com/reel", WebLinkMatcher.findMatchedRule("https://www.facebook.com/reel/987654", rules))

        // Regular YouTube watch video or Facebook homepage must NOT match /shorts or /reel rules
        assertNull(WebLinkMatcher.findMatchedRule("https://www.youtube.com/watch?v=dQw4w9WgXcQ", rules))
        assertNull(WebLinkMatcher.findMatchedRule("https://www.facebook.com/marketplace", rules))
        assertNull(WebLinkMatcher.findMatchedRule("https://www.facebook.com/realtor", rules))

        // Domain suffix spoof must NOT match
        assertNull(WebLinkMatcher.findMatchedRule("https://not-tiktok.com/video", rules))
        assertTrue(WebLinkMatcher.looksLikeUrlOrDomain("m.youtube.com/shorts/123"))
        assertFalse(WebLinkMatcher.looksLikeUrlOrDomain("hello world"))
    }
}
