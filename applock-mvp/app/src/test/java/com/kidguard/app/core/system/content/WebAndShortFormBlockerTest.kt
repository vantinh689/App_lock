package com.kidguard.app.core.system.content

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebAndShortFormBlockerTest {

    @Test
    fun `detects selected YouTube Shorts tab without blocking regular watch views`() {
        assertTrue(
            WebAndShortFormBlocker.isYoutubeShortsSelectedFromSamples(
                listOf(
                    ShortFormNodeSample("home", "home", isSelected = false),
                    ShortFormNodeSample("shorts", "shorts", isSelected = true)
                )
            )
        )

        // Unselected Shorts tab on Home screen must NOT trigger block
        assertFalse(
            WebAndShortFormBlocker.isYoutubeShortsSelectedFromSamples(
                listOf(
                    ShortFormNodeSample("home", "home", isSelected = true),
                    ShortFormNodeSample("shorts", "shorts", isSelected = false)
                )
            )
        )
    }

    @Test
    fun `detects Facebook Reels viewer and selected tab in English and Vietnamese`() {
        assertTrue(
            WebAndShortFormBlocker.isFacebookReelsActiveFromSamples(
                eventClassName = "com.facebook.fbshorts.viewer.FbShortsViewerActivity",
                samples = emptyList()
            )
        )

        assertTrue(
            WebAndShortFormBlocker.isFacebookReelsActiveFromSamples(
                eventClassName = "android.widget.FrameLayout",
                samples = listOf(
                    ShortFormNodeSample("thước phim", "thước phim, đã chọn", isSelected = true)
                )
            )
        )

        assertTrue(
            WebAndShortFormBlocker.isFacebookReelsActiveFromSamples(
                eventClassName = null,
                samples = listOf(
                    ShortFormNodeSample("reels", "", isSelected = false),
                    ShortFormNodeSample("", "like reel", isSelected = false)
                )
            )
        )

        // Regular News Feed containing an unselected "Reels" shelf title must NOT trigger block
        assertFalse(
            WebAndShortFormBlocker.isFacebookReelsActiveFromSamples(
                eventClassName = "com.facebook.katana.activity.FbMainTabActivity",
                samples = listOf(
                    ShortFormNodeSample("home", "home", isSelected = true),
                    ShortFormNodeSample("reels", "reels", isSelected = false),
                    ShortFormNodeSample("like", "like post", isSelected = false)
                )
            )
        )
    }
}
