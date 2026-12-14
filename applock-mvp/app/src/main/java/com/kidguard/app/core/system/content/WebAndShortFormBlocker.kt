package com.kidguard.app.core.system.content

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.kidguard.app.core.security.HarmfulWebCatalog
import com.kidguard.app.core.security.WebLinkMatcher
import com.kidguard.app.domain.model.SecurityConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class ShortFormNodeSample(
    val textLower: String,
    val contentDescLower: String,
    val isSelected: Boolean
)

sealed interface ContentBlockDecision {
    data class BlockedWebUrl(
        val hostPackageName: String,
        val matchedRule: String
    ) : ContentBlockDecision

    data class BlockedShortFormFeed(
        val hostPackageName: String,
        val featureTitle: String
    ) : ContentBlockDecision
}

/**
 * High-efficiency content filter inspecting:
 * 1. Browser, Custom Tab & Embedded WebView URLs against user-blocked links/domains.
 * 2. YouTube Shorts vertical player / tab inside YouTube (`com.google.android.youtube`).
 * 3. Facebook Reels vertical player / tab inside Facebook (`com.facebook.katana`, `com.facebook.lite`).
 */
@Singleton
class WebAndShortFormBlocker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val packageManager: PackageManager
) {
    @Volatile
    private var browserPackagesCache: Set<String> = KNOWN_BROWSER_PACKAGES

    @Volatile
    private var lastBrowserCacheRefreshMs: Long = 0L

    @Volatile
    private var lastShortFormBackElapsedMs: Long = 0L

    fun refreshBrowserPackages() {
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val discovered = runCatching {
            packageManager.queryIntentActivities(webIntent, PackageManager.MATCH_ALL)
                .mapNotNull { it.activityInfo?.packageName }
                .filter { it !in YOUTUBE_PACKAGES && it !in FACEBOOK_PACKAGES && it != context.packageName }
                .toSet()
        }.getOrDefault(emptySet())

        browserPackagesCache = KNOWN_BROWSER_PACKAGES + discovered
        lastBrowserCacheRefreshMs = SystemClock.elapsedRealtime()
    }

    fun isKnownBrowserPackage(packageName: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (lastBrowserCacheRefreshMs == 0L || now - lastBrowserCacheRefreshMs > BROWSER_CACHE_TTL_MS) {
            refreshBrowserPackages()
        }
        return packageName in browserPackagesCache
    }

    fun shouldInspectContentEventsForPackage(
        packageName: String,
        config: SecurityConfig,
        hasBlockedWebRules: Boolean
    ): Boolean {
        val inspectYoutube = (config.blockYoutubeShorts || (config.kidModeEnabled && config.kidModeBlockShortVideos)) &&
            packageName in YOUTUBE_PACKAGES
        val inspectFacebook = (config.blockFacebookReels || (config.kidModeEnabled && config.kidModeBlockShortVideos)) &&
            packageName in FACEBOOK_PACKAGES
        if (inspectYoutube || inspectFacebook) return true

        val kidWebFiltering = config.kidModeEnabled &&
            (config.kidModeBlockHarmfulWeb || config.kidModeBlockShortVideos || config.kidModeBlockTikTok)
        if (hasBlockedWebRules || kidWebFiltering) {
            // Inspect browsers AND apps capable of hosting Chrome Custom Tabs / WebViews
            return packageName != context.packageName
        }
        return false
    }

    fun canDispatchShortFormBackNow(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastShortFormBackElapsedMs < SHORT_FORM_BACK_COOLDOWN_MS) {
            return false
        }
        lastShortFormBackElapsedMs = now
        return true
    }

    /**
     * Inspects [rootNode] and recycles it on API < 33 before returning.
     */
    fun inspectActiveWindow(
        packageName: String,
        eventClassName: String?,
        config: SecurityConfig,
        effectiveBlockedWebRules: Set<String>,
        isWebRuleTemporarilyUnlocked: (String) -> Boolean,
        rootNodeProvider: () -> AccessibilityNodeInfo?
    ): ContentBlockDecision? {
        val checkYoutube = (config.blockYoutubeShorts || (config.kidModeEnabled && config.kidModeBlockShortVideos)) &&
            packageName in YOUTUBE_PACKAGES
        val checkFacebook = (config.blockFacebookReels || (config.kidModeEnabled && config.kidModeBlockShortVideos)) &&
            packageName in FACEBOOK_PACKAGES
        val kidWebFiltering = config.kidModeEnabled &&
            (config.kidModeBlockHarmfulWeb || config.kidModeBlockShortVideos || config.kidModeBlockTikTok)
        val checkWeb = effectiveBlockedWebRules.isNotEmpty() || kidWebFiltering

        if (!checkYoutube && !checkFacebook && !checkWeb) return null

        val root = rootNodeProvider() ?: return null
        try {
            // 1. Native YouTube Shorts check
            if (checkYoutube && detectYoutubeShortsInTree(root)) {
                return ContentBlockDecision.BlockedShortFormFeed(
                    hostPackageName = packageName,
                    featureTitle = "YouTube Shorts"
                )
            }

            // 2. Native Facebook Reels check
            if (checkFacebook && detectFacebookReelsInTree(root, eventClassName)) {
                return ContentBlockDecision.BlockedShortFormFeed(
                    hostPackageName = packageName,
                    featureTitle = "Facebook Reels"
                )
            }

            // 3. Browser / Custom-Tab / In-App WebView blocked link & Kid Mode harmful web shield
            if (checkWeb) {
                val detectedUrl = if (isKnownBrowserPackage(packageName)) {
                    extractBrowserUrl(root, packageName)
                } else {
                    extractCustomTabOrWebViewUrl(root)
                }

                if (!detectedUrl.isNullOrBlank()) {
                    val customRule = WebLinkMatcher.findMatchedRule(
                        rawUrlOrText = detectedUrl,
                        normalizedRules = effectiveBlockedWebRules
                    )
                    val harmfulRule = if (customRule == null && kidWebFiltering) {
                        HarmfulWebCatalog.findMatchedHarmfulRule(
                            rawUrlOrText = detectedUrl,
                            includeHarmfulFilter = config.kidModeBlockHarmfulWeb,
                            includeShortVideoWebFeeds = config.kidModeBlockShortVideos,
                            includeTikTokWebFeeds = config.kidModeBlockTikTok
                        )
                    } else {
                        null
                    }
                    val matchedRule = customRule ?: harmfulRule
                    if (matchedRule != null && !isWebRuleTemporarilyUnlocked(matchedRule)) {
                        return ContentBlockDecision.BlockedWebUrl(
                            hostPackageName = packageName,
                            matchedRule = matchedRule
                        )
                    }
                }
            }
            return null
        } finally {
            recycleIfLegacy(root)
        }
    }

    private fun detectYoutubeShortsInTree(root: AccessibilityNodeInfo): Boolean {
        for (viewId in YOUTUBE_SHORTS_VIEW_IDS) {
            val found = runCatching { root.findAccessibilityNodeInfosByViewId(viewId) }.getOrNull()
            if (!found.isNullOrEmpty()) {
                val hasVisible = found.any { it.isVisibleToUser }
                found.forEach { recycleIfLegacy(it) }
                if (hasVisible) return true
            }
        }
        val samples = collectBoundedSamples(root, maxDepth = 7, maxNodes = 72)
        return isYoutubeShortsSelectedFromSamples(samples)
    }

    private fun detectFacebookReelsInTree(
        root: AccessibilityNodeInfo,
        eventClassName: String?
    ): Boolean {
        for (viewId in FACEBOOK_REELS_VIEW_IDS) {
            val found = runCatching { root.findAccessibilityNodeInfosByViewId(viewId) }.getOrNull()
            if (!found.isNullOrEmpty()) {
                val hasVisible = found.any { it.isVisibleToUser }
                found.forEach { recycleIfLegacy(it) }
                if (hasVisible) return true
            }
        }
        val samples = collectBoundedSamples(root, maxDepth = 7, maxNodes = 84)
        return isFacebookReelsActiveFromSamples(eventClassName, samples)
    }

    private fun extractBrowserUrl(root: AccessibilityNodeInfo, packageName: String): String? {
        val candidateIds = (BROWSER_URL_BAR_IDS[packageName].orEmpty() + GENERIC_URL_BAR_IDS).distinct()
        for (viewId in candidateIds) {
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(viewId) }.getOrNull()
            if (!nodes.isNullOrEmpty()) {
                var extracted: String? = null
                for (node in nodes) {
                    // Note: If the user is actively typing in an unfocused/focused omnibox, still check URL!
                    val text = node.text?.toString()?.trim()
                    if (extracted == null && !text.isNullOrEmpty()) {
                        extracted = text
                    }
                    recycleIfLegacy(node)
                }
                if (!extracted.isNullOrEmpty()) return extracted
            }
        }
        return findUrlInEditTextOrWebView(root, requireWebViewPresence = false)
    }

    private fun extractCustomTabOrWebViewUrl(root: AccessibilityNodeInfo): String? {
        for (viewId in GENERIC_URL_BAR_IDS) {
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(viewId) }.getOrNull()
            if (!nodes.isNullOrEmpty()) {
                var extracted: String? = null
                for (node in nodes) {
                    val text = node.text?.toString()?.trim()
                    if (extracted == null && !text.isNullOrEmpty()) {
                        extracted = text
                    }
                    recycleIfLegacy(node)
                }
                if (!extracted.isNullOrEmpty()) return extracted
            }
        }
        return findUrlInEditTextOrWebView(root, requireWebViewPresence = true)
    }

    private fun findUrlInEditTextOrWebView(
        root: AccessibilityNodeInfo,
        requireWebViewPresence: Boolean
    ): String? {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>(32)
        queue.addLast(root to 0)
        var visited = 0
        var hasWebView = !requireWebViewPresence
        val urlCandidates = ArrayList<String>(4)

        while (queue.isNotEmpty() && visited < 80) {
            val (node, depth) = queue.removeFirst()
            visited++
            try {
                val cls = node.className?.toString().orEmpty()
                if (!hasWebView && WEBVIEW_CLASS_TOKENS.any { cls.contains(it) }) {
                    hasWebView = true
                }

                if (!requireWebViewPresence && cls.endsWith("EditText")) {
                    val text = node.text?.toString()?.trim()
                    if (!text.isNullOrEmpty() && text.length <= 512 && WebLinkMatcher.looksLikeUrlOrDomain(text)) {
                        urlCandidates.add(text)
                    }
                } else if (requireWebViewPresence) {
                    val text = node.text?.toString()?.trim()
                    if (!text.isNullOrEmpty() && text.length <= 512 && WebLinkMatcher.looksLikeUrlOrDomain(text)) {
                        urlCandidates.add(text)
                    }
                    val desc = node.contentDescription?.toString()?.trim()
                    if (!desc.isNullOrEmpty() && desc.length <= 512 && WebLinkMatcher.looksLikeUrlOrDomain(desc)) {
                        urlCandidates.add(desc)
                    }
                }

                if (depth < 7) {
                    val count = node.childCount.coerceAtMost(16)
                    for (i in 0 until count) {
                        if (visited + queue.size >= 80) break
                        val child = node.getChild(i) ?: continue
                        queue.addLast(child to (depth + 1))
                    }
                }
            } finally {
                if (node !== root) recycleIfLegacy(node)
            }
        }

        while (queue.isNotEmpty()) {
            val (rem, _) = queue.removeFirst()
            if (rem !== root) recycleIfLegacy(rem)
        }

        return if (hasWebView) urlCandidates.firstOrNull() else null
    }

    private fun collectBoundedSamples(
        root: AccessibilityNodeInfo,
        maxDepth: Int,
        maxNodes: Int
    ): List<ShortFormNodeSample> {
        val samples = ArrayList<ShortFormNodeSample>(32)
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>(32)
        queue.addLast(root to 0)
        var visited = 0

        while (queue.isNotEmpty() && visited < maxNodes) {
            val (node, depth) = queue.removeFirst()
            visited++
            try {
                val text = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                if (text.isNotEmpty() || desc.isNotEmpty() || node.isSelected) {
                    samples.add(
                        ShortFormNodeSample(
                            textLower = text,
                            contentDescLower = desc,
                            isSelected = node.isSelected
                        )
                    )
                }

                if (depth < maxDepth) {
                    val count = node.childCount.coerceAtMost(16)
                    for (i in 0 until count) {
                        if (visited + queue.size >= maxNodes) break
                        val child = node.getChild(i) ?: continue
                        queue.addLast(child to (depth + 1))
                    }
                }
            } finally {
                if (node !== root) recycleIfLegacy(node)
            }
        }

        while (queue.isNotEmpty()) {
            val (rem, _) = queue.removeFirst()
            if (rem !== root) recycleIfLegacy(rem)
        }
        return samples
    }

    private fun recycleIfLegacy(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            runCatching { node.recycle() }
        }
    }

    companion object {
        private const val BROWSER_CACHE_TTL_MS = 120_000L
        private const val SHORT_FORM_BACK_COOLDOWN_MS = 1_100L

        val YOUTUBE_PACKAGES = setOf(
            "com.google.android.youtube",
            "com.google.android.apps.youtube.mango"
        )

        val FACEBOOK_PACKAGES = setOf(
            "com.facebook.katana",
            "com.facebook.lite"
        )

        val KNOWN_BROWSER_PACKAGES = setOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.chrome.canary",
            "com.sec.android.app.sbrowser",
            "com.sec.android.app.sbrowser.beta",
            "org.mozilla.firefox",
            "org.mozilla.fenix",
            "org.mozilla.focus",
            "com.microsoft.emmx",
            "com.brave.browser",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.coccoc.trinhduyet",
            "com.duckduckgo.mobile.android",
            "com.mi.globalbrowser",
            "com.android.browser",
            "com.heytap.browser",
            "com.vivo.browser"
        )

        private val YOUTUBE_SHORTS_VIEW_IDS = listOf(
            "com.google.android.youtube:id/reel_recycler",
            "com.google.android.youtube:id/reel_player_page_container",
            "com.google.android.youtube:id/reel_watch_fragment_root",
            "com.google.android.youtube:id/reel_watch_player",
            "com.google.android.youtube:id/reel_progress_bar",
            "com.google.android.youtube:id/shorts_player_container"
        )

        private val FACEBOOK_REELS_VIEW_IDS = listOf(
            "com.facebook.katana:id/fb_shorts_viewer_root",
            "com.facebook.katana:id/reels_viewer_container",
            "com.facebook.lite:id/reels_player_container"
        )

        private val FACEBOOK_REELS_CLASS_TOKENS = listOf(
            "fbshorts",
            "reelplayer",
            "reelsviewer",
            "reelsactivity"
        )

        // Dedicated action labels that appear ONLY inside the active Facebook Reels vertical viewer
        private val FACEBOOK_REEL_PLAYER_ACTION_PHRASES = listOf(
            "like reel",
            "comment on reel",
            "share reel",
            "send reel",
            "more options for this reel",
            "thích thước phim",
            "bình luận về thước phim",
            "chia sẻ thước phim",
            "gửi thước phim",
            "tùy chọn khác cho thước phim"
        )

        private val BROWSER_URL_BAR_IDS = mapOf(
            "com.android.chrome" to listOf(
                "com.android.chrome:id/url_bar",
                "com.android.chrome:id/url_bar_title",
                "com.android.chrome:id/custom_tab_toolbar_url_bar"
            ),
            "com.chrome.beta" to listOf(
                "com.chrome.beta:id/url_bar",
                "com.chrome.beta:id/url_bar_title"
            ),
            "com.chrome.dev" to listOf(
                "com.chrome.dev:id/url_bar",
                "com.chrome.dev:id/url_bar_title"
            ),
            "com.sec.android.app.sbrowser" to listOf(
                "com.sec.android.app.sbrowser:id/location_bar_edit_text",
                "com.sec.android.app.sbrowser:id/custom_tab_toolbar_url_bar"
            ),
            "org.mozilla.firefox" to listOf(
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox:id/mozac_browser_customtab_url",
                "org.mozilla.firefox:id/url_bar_title"
            ),
            "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
            "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
            "com.brave.browser" to listOf(
                "com.brave.browser:id/url_bar",
                "com.brave.browser:id/url_bar_title"
            ),
            "com.coccoc.trinhduyet" to listOf("com.coccoc.trinhduyet:id/url_bar"),
            "com.duckduckgo.mobile.android" to listOf(
                "com.duckduckgo.mobile.android:id/omnibarTextInput"
            )
        )

        private val GENERIC_URL_BAR_IDS = listOf(
            "com.android.chrome:id/url_bar",
            "com.android.chrome:id/url_bar_title",
            "com.android.chrome:id/custom_tab_toolbar_url_bar",
            "com.sec.android.app.sbrowser:id/location_bar_edit_text",
            "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
            "org.mozilla.firefox:id/mozac_browser_customtab_url",
            "org.mozilla.firefox:id/url_bar_title",
            "com.microsoft.emmx:id/url_bar",
            "com.brave.browser:id/url_bar",
            "com.coccoc.trinhduyet:id/url_bar",
            "com.duckduckgo.mobile.android:id/omnibarTextInput"
        )

        private val WEBVIEW_CLASS_TOKENS = listOf(
            "android.webkit.WebView",
            "org.chromium.",
            "com.uc.webkit"
        )

        fun isYoutubeShortsSelectedFromSamples(samples: List<ShortFormNodeSample>): Boolean {
            return samples.any { sample ->
                sample.isSelected && (
                    sample.textLower == "shorts" ||
                        sample.contentDescLower == "shorts" ||
                        sample.contentDescLower.startsWith("shorts,")
                    )
            }
        }

        fun isFacebookReelsActiveFromSamples(
            eventClassName: String?,
            samples: List<ShortFormNodeSample>
        ): Boolean {
            val clsLower = eventClassName?.lowercase(Locale.ROOT).orEmpty()
            if (clsLower.isNotEmpty() && FACEBOOK_REELS_CLASS_TOKENS.any { clsLower.contains(it) }) {
                return true
            }

            // 1. Selected Facebook Reels navigation tab (English "Reels" / Vietnamese "Thước phim")
            val hasSelectedReelsTab = samples.any { sample ->
                sample.isSelected && (
                    sample.textLower == "reels" ||
                        sample.textLower == "thước phim" ||
                        sample.contentDescLower == "reels" ||
                        sample.contentDescLower == "thước phim" ||
                        sample.contentDescLower.startsWith("reels,") ||
                        sample.contentDescLower.startsWith("reels ") ||
                        sample.contentDescLower.startsWith("thước phim,") ||
                        sample.contentDescLower.startsWith("thước phim ")
                    )
            }
            if (hasSelectedReelsTab) return true

            // 2. Active full-screen Reels viewer controls (requires dedicated Reel player action labels
            // so a mere "Reels" tray preview inside normal News Feed never false-triggers)
            var playerActionMatches = 0
            var hasStandaloneReelsHeader = false
            var hasOriginalAudioOrCreateCue = false

            for (sample in samples) {
                val combined = "${sample.textLower} | ${sample.contentDescLower}"
                if (FACEBOOK_REEL_PLAYER_ACTION_PHRASES.any { phrase -> combined.contains(phrase) }) {
                    playerActionMatches++
                    if (playerActionMatches >= 1) return true
                }
                if (sample.textLower == "reels" || sample.textLower == "thước phim") {
                    hasStandaloneReelsHeader = true
                }
                if (
                    combined.contains("original audio") ||
                    combined.contains("âm thanh gốc") ||
                    combined.contains("my reels") ||
                    combined.contains("thước phim của tôi")
                ) {
                    hasOriginalAudioOrCreateCue = true
                }
            }

            return hasStandaloneReelsHeader && hasOriginalAudioOrCreateCue
        }
    }
}
