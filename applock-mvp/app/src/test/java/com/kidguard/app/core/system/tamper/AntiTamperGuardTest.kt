package com.kidguard.app.core.system.tamper

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AntiTamperGuardTest {

    private val ownPkg = "com.kidguard.app"
    private val appName = "vaultguard app lock"
    private val serviceLabel = "vaultguard zero-delay lock engine"
    private val adminLabel = "vaultguard anti-uninstall protection"

    @Test
    fun `AntiTamperSessionManager enforces exact 30-second monotonic window and instant revocation`() {
        var clockMs = 10_000L
        val session = AntiTamperSessionManager(elapsedRealtimeProvider = { clockMs })

        assertFalse(session.isAdminSessionUnlocked)

        session.unlockAdminSession() // Default 30_000L
        assertTrue(session.isAdminSessionUnlocked)

        clockMs += 29_999L
        assertTrue(session.isAdminSessionUnlocked)

        clockMs += 1L // Exactly 30,000ms elapsed -> must expire
        assertFalse(session.isAdminSessionUnlocked)

        // Revocation on screen-off clears active window immediately
        session.unlockAdminSession()
        assertTrue(session.isAdminSessionUnlocked)
        session.revokeAdminSession()
        assertFalse(session.isAdminSessionUnlocked)
    }

    @Test
    fun `detects VaultGuard App Info, Clear Data, Device Admin, Accessibility, and PackageInstaller screens`() {
        // 1. App Info Force Stop / Uninstall screen
        assertTrue(
            eval(
                WindowInspectionSnapshot(
                    packageName = "com.android.settings",
                    eventClassName = "com.android.settings.applications.InstalledAppDetailsTop",
                    collectedTexts = listOf("app info", "vaultguard app lock", "force stop", "uninstall"),
                    collectedViewIds = listOf("com.android.settings:id/entity_header_title")
                )
            )
        )

        // 2. Storage Clear Data screen (even when class name is generic SubSettings)
        assertTrue(
            eval(
                WindowInspectionSnapshot(
                    packageName = "com.android.settings",
                    eventClassName = "com.android.settings.SubSettings",
                    collectedTexts = listOf("storage", "vaultguard app lock", "clear storage", "clear cache"),
                    collectedViewIds = emptyList()
                )
            )
        )

        // 3. Device Admin deactivation screen
        assertTrue(
            eval(
                WindowInspectionSnapshot(
                    packageName = "com.android.settings",
                    eventClassName = "com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd",
                    collectedTexts = listOf("vaultguard anti-uninstall protection", "deactivate this device admin app"),
                    collectedViewIds = listOf("com.android.settings:id/admin_name")
                )
            )
        )

        // 4. Accessibility Service toggle detail screen
        assertTrue(
            eval(
                WindowInspectionSnapshot(
                    packageName = "com.android.settings",
                    eventClassName = "com.android.settings.SubSettings",
                    collectedTexts = listOf(
                        "vaultguard zero-delay lock engine",
                        "used exclusively to detect when a protected app opens"
                    ),
                    collectedViewIds = emptyList()
                )
            )
        )

        // 5. Package Installer uninstall confirmation dialog
        assertTrue(
            eval(
                WindowInspectionSnapshot(
                    packageName = "com.google.android.packageinstaller",
                    eventClassName = "android.app.AlertDialog",
                    collectedTexts = listOf("vaultguard app lock", "do you want to uninstall this app?"),
                    collectedViewIds = emptyList()
                )
            )
        )
    }

    @Test
    fun `ignores non-monitored apps, unrelated App Info screens, and general Settings app lists`() {
        // Mentioning "VaultGuard" inside a chat app must NEVER trigger anti-tamper
        assertFalse(
            eval(
                WindowInspectionSnapshot(
                    packageName = "com.whatsapp",
                    eventClassName = "com.whatsapp.Conversation",
                    collectedTexts = listOf("vaultguard app lock", "force stop", "uninstall"),
                    collectedViewIds = emptyList()
                )
            )
        )

        // Viewing Chrome's App Info screen must NEVER trigger anti-tamper
        assertFalse(
            eval(
                WindowInspectionSnapshot(
                    packageName = "com.android.settings",
                    eventClassName = "com.android.settings.applications.InstalledAppDetailsTop",
                    collectedTexts = listOf("app info", "chrome", "force stop", "disable"),
                    collectedViewIds = listOf("com.android.settings:id/entity_header_title")
                )
            )
        )

        // Scrolling general "All Apps" list where VaultGuard is just a list item without tamper controls
        assertFalse(
            eval(
                WindowInspectionSnapshot(
                    packageName = "com.android.settings",
                    eventClassName = "com.android.settings.Settings\$ManageApplicationsActivity",
                    collectedTexts = listOf("apps", "calculator", "vaultguard app lock", "42 mb", "youtube"),
                    collectedViewIds = listOf("android:id/title")
                )
            )
        )
    }

    private fun eval(snapshot: WindowInspectionSnapshot): Boolean {
        return AntiTamperGuard.evaluateSnapshot(
            snapshot = snapshot,
            ownPackageLower = ownPkg,
            appNameLower = appName,
            serviceLabelLower = serviceLabel,
            adminLabelLower = adminLabel
        )
    }
}
