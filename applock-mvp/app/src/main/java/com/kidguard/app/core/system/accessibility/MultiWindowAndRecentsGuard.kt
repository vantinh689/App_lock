package com.kidguard.app.core.system.accessibility

import com.kidguard.app.domain.model.LockedApp
import java.util.Locale

/**
 * Pure, unit-testable evaluator for:
 * 1. Multi-Window / Split-Screen / Freeform Pop-up window inspection (`TYPE_APPLICATION` windows).
 * 2. SystemUI / Quickstep Launcher Recents & Overview transition detection (`Strict Recents Protection`).
 */
object MultiWindowAndRecentsGuard {

    private val RECENTS_CLASS_TOKENS = listOf(
        "recents",
        "overview",
        "taskswitcher",
        "multitask",
        "recentapps"
    )

    private val RECENTS_LABEL_EXACT_OR_PHRASES = listOf(
        "recent apps",
        "recents",
        "overview"
    )

    /**
     * Returns the first visible [LockedApp] across all active `TYPE_APPLICATION` windows
     * (Split-Screen, Freeform, Picture-in-Picture / Pop-up View) that does NOT currently
     * hold a valid unlock session.
     */
    fun findUnauthorizedLockedWindow(
        visibleApplicationPackages: Iterable<String>,
        ownPackageName: String,
        lookupLockedApp: (String) -> LockedApp?,
        isPackageUnlocked: (String) -> Boolean
    ): LockedApp? {
        for (pkg in visibleApplicationPackages) {
            if (pkg.isBlank() || pkg == ownPackageName) continue
            val lockedApp = lookupLockedApp(pkg) ?: continue
            if (lockedApp.isLocked && !isPackageUnlocked(pkg)) {
                return lockedApp
            }
        }
        return null
    }

    /**
     * Detects when the user opens the Android Recents / Overview task switcher across AOSP SystemUI,
     * Pixel Quickstep, Samsung One UI, Xiaomi MIUI/HyperOS, and ColorOS launchers.
     */
    fun isRecentsOrOverviewEvent(
        packageName: String,
        className: String?,
        eventTexts: List<String>,
        contentDescription: String?
    ): Boolean {
        val clsLower = className?.lowercase(Locale.ROOT).orEmpty()
        if (clsLower.isNotEmpty() && RECENTS_CLASS_TOKENS.any { token -> clsLower.contains(token) }) {
            return true
        }

        // SystemUI or Launcher emitting explicit "Recent apps" / "Overview" window title/description
        val isSystemUiOrLauncher = packageName == "com.android.systemui" ||
            packageName.contains("launcher", ignoreCase = true) ||
            packageName == "com.miui.home"

        if (!isSystemUiOrLauncher) return false

        val descLower = contentDescription?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (descLower.isNotEmpty() && RECENTS_LABEL_EXACT_OR_PHRASES.any { descLower == it }) {
            return true
        }

        return eventTexts.any { raw ->
            val normalized = raw.trim().lowercase(Locale.ROOT)
            normalized.isNotEmpty() && RECENTS_LABEL_EXACT_OR_PHRASES.any { normalized == it }
        }
    }
}
