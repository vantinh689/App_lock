package com.kidguard.app.core.system

/**
 * Critical system packages recommended for locking during setup to prevent intruders
 * from force-stopping VaultGuard, revoking permissions, or uninstalling protected apps.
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

    val AUTO_SUGGEST_CRITICAL = setOf(
        ANDROID_SETTINGS,
        GOOGLE_PLAY_STORE
    ) + PACKAGE_INSTALLERS
}
