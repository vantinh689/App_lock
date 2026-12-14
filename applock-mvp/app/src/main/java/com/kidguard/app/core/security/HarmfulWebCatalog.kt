package com.kidguard.app.core.security

import java.util.Locale

/**
 * 100% Offline Harmful Web & Link Catalog used by Kid Mode.
 *
 * Blocks:
 * 1. Explicit adult/NSFW domains, TLDs, and explicit URL tokens.
 * 2. Online gambling, casino, and sports-betting sites.
 * 3. APK sideloading / modded-game download portals & browser game portals.
 * 4. Short-form addictive video web feeds when [includeShortVideoWebFeeds] is enabled.
 */
object HarmfulWebCatalog {

    val TIKTOK_WEB_RULES = setOf(
        "tiktok.com",
        "tiktokv.com",
        "douyin.com"
    )

    val SHORT_VIDEO_WEB_RULES = setOf(
        "kwai.com",
        "snackvideo.com",
        "likee.video",
        "youtube.com/shorts",
        "youtu.be/shorts",
        "facebook.com/reel",
        "facebook.com/reels",
        "instagram.com/reels"
    )

    val HARMFUL_AND_SIDELOAD_DOMAINS = setOf(
        // Adult / Explicit
        "pornhub.com",
        "xvideos.com",
        "xnxx.com",
        "xhamster.com",
        "redtube.com",
        "youporn.com",
        "onlyfans.com",
        "chaturbate.com",
        "rule34.xxx",
        "nhentai.net",
        // Gambling / Betting
        "bet365.com",
        "1xbet.com",
        "stake.com",
        "draftkings.com",
        "fanduel.com",
        // APK Sideload / Modded Game & Online Game Portals
        "apkpure.com",
        "apkmirror.com",
        "happymod.com",
        "aptoide.com",
        "uptodown.com",
        "apkcombo.com",
        "moddroid.com",
        "an1.com",
        "poki.com",
        "crazygames.com",
        "y8.com",
        "friv.com",
        "roblox.com",
        "itch.io"
    )

    private val BLOCKED_HARMFUL_TLDS = setOf(
        "xxx",
        "porn",
        "sex",
        "adult",
        "cam",
        "bet",
        "casino"
    )

    private val HARMFUL_HOST_OR_PATH_TOKENS = setOf(
        "porn",
        "porno",
        "xnxx",
        "xvideos",
        "xhamster",
        "hentai",
        "nsfw",
        "redtube",
        "youporn",
        "onlyfans",
        "chaturbate",
        "livejasmin",
        "stripchat",
        "bongacams",
        "erotic",
        "camgirl",
        "casino",
        "gambling",
        "1xbet",
        "bet365",
        "sportsbet",
        "slot88",
        "happymod",
        "modapk",
        "apkpure",
        "apkcombo"
    )

    private val TOKEN_SPLIT_REGEX = Regex("[^a-z0-9]+")

    /**
     * Checks [rawUrlOrText] against Kid Mode's offline harmful domains, TLDs,
     * host/path tokens, and (optionally) short-video web rules.
     *
     * Returns a short reason/rule label if blocked, or `null` if safe.
     */
    fun findMatchedHarmfulRule(
        rawUrlOrText: String,
        includeHarmfulFilter: Boolean,
        includeShortVideoWebFeeds: Boolean,
        includeTikTokWebFeeds: Boolean = includeShortVideoWebFeeds
    ): String? {
        if (rawUrlOrText.isBlank()) return null

        if (includeTikTokWebFeeds) {
            val tiktokMatch = WebLinkMatcher.findMatchedRule(rawUrlOrText, TIKTOK_WEB_RULES)
            if (tiktokMatch != null) return tiktokMatch
        }

        if (includeShortVideoWebFeeds) {
            val shortMatch = WebLinkMatcher.findMatchedRule(rawUrlOrText, SHORT_VIDEO_WEB_RULES)
            if (shortMatch != null) return shortMatch
        }

        if (!includeHarmfulFilter) return null

        val domainMatch = WebLinkMatcher.findMatchedRule(rawUrlOrText, HARMFUL_AND_SIDELOAD_DOMAINS)
        if (domainMatch != null) return domainMatch

        val candidates = WebLinkMatcher.parseUrlCandidates(rawUrlOrText)
        for (candidate in candidates) {
            val tld = candidate.host.substringAfterLast('.', "")
            if (tld in BLOCKED_HARMFUL_TLDS) {
                return "kid-shield: .$tld"
            }

            val hostTokens = candidate.host.split(TOKEN_SPLIT_REGEX)
            for (token in hostTokens) {
                if (token in HARMFUL_HOST_OR_PATH_TOKENS) {
                    return "kid-shield: $token"
                }
            }

            if (candidate.pathAndQuery.isNotEmpty()) {
                val pathTokens = candidate.pathAndQuery.lowercase(Locale.US).split(TOKEN_SPLIT_REGEX)
                for (token in pathTokens) {
                    if (token in HARMFUL_HOST_OR_PATH_TOKENS) {
                        return "kid-shield: $token"
                    }
                }
            }
        }

        return null
    }
}
