package com.kidguard.app.core.system

import com.kidguard.app.core.security.HarmfulWebCatalog
import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.model.SecurityConfig

internal fun SecurityConfig.kidModeCategory(pkg: String, category: AppCategory?): AppCategory? = when {
    !kidModeEnabled -> null
    kidModeBlockTikTok && SystemProtectionPackages.isTikTokPackage(pkg) -> AppCategory.SOCIAL_MESSAGING
    kidModeBlockAppInstalls && pkg in SystemProtectionPackages.KID_MODE_INSTALL_BLOCKERS -> AppCategory.SYSTEM_CRITICAL
    kidModeBlockShortVideos && pkg in SystemProtectionPackages.SHORT_VIDEO_APPS -> AppCategory.SOCIAL_MESSAGING
    kidModeLockGames && category == AppCategory.GAMES -> AppCategory.GAMES
    else -> null
}

internal fun SecurityConfig.effectiveLock(
    pkg: String, manual: LockedApp?, category: AppCategory?, label: String?
): LockedApp? {
    if (manual?.isLocked == true) return manual
    val enforced = kidModeCategory(pkg, category) ?: return null
    return LockedApp(pkg, label ?: pkg, isLocked = true, category = enforced)
}

internal fun SecurityConfig.kidModeWebRules(): List<String> {
    if (!kidModeEnabled) return emptyList()
    return buildSet {
        if (kidModeBlockTikTok) addAll(HarmfulWebCatalog.TIKTOK_WEB_RULES)
        if (kidModeBlockShortVideos) addAll(HarmfulWebCatalog.SHORT_VIDEO_WEB_RULES)
        if (kidModeBlockHarmfulWeb) addAll(HarmfulWebCatalog.HARMFUL_AND_SIDELOAD_DOMAINS)
    }.sorted()
}
