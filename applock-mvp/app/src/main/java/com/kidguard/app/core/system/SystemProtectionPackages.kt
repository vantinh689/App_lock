package com.kidguard.app.core.system

/**
 * Critical system, App Store, Package Installer, TikTok, and Short-Video packages
 * used for anti-bypass protection and Kid Mode enforcement.
 */
object SystemProtectionPackages {
    const val ANDROID_SETTINGS = "com.android.settings"
    const val GOOGLE_PLAY_STORE = "com.android.vending"

    val PACKAGE_INSTALLERS = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller"
    )

    val APP_STORES_AND_SIDELOADERS = setOf(
        GOOGLE_PLAY_STORE,
        "com.sec.android.app.samsungapps",   // Samsung Galaxy Store
        "com.xiaomi.market",                 // Xiaomi GetApps
        "com.heytap.market",                 // Oppo/Realme App Market
        "com.oppo.market",
        "com.vivo.appstore",                 // Vivo App Store
        "com.huawei.appmarket",              // Huawei AppGallery
        "com.apkpure.aegon",                 // APKPure
        "com.aptoide.partners",              // Aptoide
        "cm.aptoide.pt",
        "com.taptap",                        // TapTap Game Store
        "com.taptap.global",
        "com.happymod.apk"                   // HappyMod
    )

    val TIKTOK_PACKAGES = setOf(
        "com.zhiliaoapp.musically",          // TikTok Global
        "com.zhiliaoapp.musically.go",       // TikTok Lite Global
        "com.ss.android.ugc.trill",          // TikTok Asia / Vietnam
        "com.ss.android.ugc.trill.go",       // TikTok Lite Asia
        "com.ss.android.ugc.aweme",          // Douyin
        "com.ss.android.ugc.tiktok",         // TikTok alternate ID
        "com.tiktok.android.music"           // TikTok Music
    )

    val SHORT_VIDEO_APPS = setOf(
        "com.kwai.video",                    // Kwai
        "com.kwai.bulldog",                  // SnackVideo
        "video.like"                         // Likee
    )

    val AUTO_SUGGEST_CRITICAL = setOf(
        ANDROID_SETTINGS,
        GOOGLE_PLAY_STORE
    ) + PACKAGE_INSTALLERS

    /** Packages auto-locked whenever Kid Mode's "Block App & Game Installs" is active. */
    val KID_MODE_INSTALL_BLOCKERS = setOf(ANDROID_SETTINGS) +
        PACKAGE_INSTALLERS +
        APP_STORES_AND_SIDELOADERS

    fun isTikTokPackage(packageName: String): Boolean {
        return packageName in TIKTOK_PACKAGES ||
            packageName.contains("tiktok", ignoreCase = true) ||
            packageName.startsWith("com.zhiliaoapp.musically", ignoreCase = true) ||
            packageName.startsWith("com.ss.android.ugc.trill", ignoreCase = true)
    }
}
