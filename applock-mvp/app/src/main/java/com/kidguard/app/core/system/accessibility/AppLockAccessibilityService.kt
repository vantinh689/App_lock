package com.kidguard.app.core.system.accessibility

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.kidguard.app.MainActivity
import com.kidguard.app.core.security.VaultAdminSessionManager
import com.kidguard.app.core.system.content.ContentBlockDecision
import com.kidguard.app.core.system.content.WebAndShortFormBlocker
import com.kidguard.app.core.system.overlay.OverlayLockManager
import com.kidguard.app.core.system.tamper.AntiTamperGuard
import com.kidguard.app.core.system.tamper.AntiTamperSessionManager
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.ui.lockoverlay.BiometricAuthActivity
import com.kidguard.app.ui.lockoverlay.ManageSpaceProtectionActivity
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Primary zero-delay foreground launch detector + Multi-Window Guard + Strict Recents + Layer 2 Anti-Tamper.
 *
 * - `TYPE_WINDOW_STATE_CHANGED`: O(1) in-memory evaluation against [LockEngineStateHolder]
 *   with synchronous Main-thread [OverlayLockManager] attachment + Strict Recents re-lock.
 * - `getWindows()` (`flagRetrieveInteractiveWindows`): Scans all active `TYPE_APPLICATION` windows
 *   so locked apps visible in Split-Screen or Freeform Pop-up mode are immediately shielded.
 * - `TYPE_WINDOW_CONTENT_CHANGED`: Throttled multi-window check + `AntiTamperGuard` inspection
 *   for `com.android.settings` and Android Package Installers.
 */
@AndroidEntryPoint
class AppLockAccessibilityService : AccessibilityService() {

    @Inject
    lateinit var stateHolder: LockEngineStateHolder

    @Inject
    lateinit var unlockSessionTracker: UnlockSessionTracker

    @Inject
    lateinit var overlayLockManager: OverlayLockManager

    @Inject
    lateinit var fallbackResolver: ForegroundAppFallbackResolver

    @Inject
    lateinit var antiTamperGuard: AntiTamperGuard

    @Inject
    lateinit var antiTamperSessionManager: AntiTamperSessionManager

    @Inject
    lateinit var webAndShortFormBlocker: WebAndShortFormBlocker

    @Inject
    lateinit var keyguardManager: KeyguardManager

    @Inject
    lateinit var powerManager: PowerManager

    @Inject
    lateinit var vaultAdminSessionManager: VaultAdminSessionManager

    @Volatile
    private var lastObservedAppPackage: String? = null

    @Volatile
    private var lastMultiWindowContentCheckElapsedMs: Long = 0L

    @Volatile
    private var lastContentFilterCheckElapsedMs: Long = 0L

    private var cachedImePackages: Set<String> = emptySet()
    private var lastImeCacheRefreshMs: Long = 0L

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    unlockSessionTracker.revokeAllSessions()
                    vaultAdminSessionManager.revokeAdminAuthentication()
                    antiTamperSessionManager.revokeAdminSession()
                    overlayLockManager.dismissOverlay()
                }

                Intent.ACTION_USER_PRESENT -> {
                    val resumeCandidate = fallbackResolver.resolveRecentForegroundPackage(60_000L)
                        ?: lastObservedAppPackage
                    if (!resumeCandidate.isNullOrBlank()) {
                        evaluateForegroundPackage(resumeCandidate, className = null)
                    }
                    enforceMultiWindowProtectionIfNeeded()
                }
            }
        }
    }

    private var isReceiverRegistered = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        stateHolder.isAccessibilityServiceRunning = true
        refreshInputMethodPackages()
        webAndShortFormBlocker.refreshBrowserPackages()
        registerScreenReceiver()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventType = event?.eventType ?: return
        if (
            eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return
        }

        // Never render overlays while the Android OS lockscreen/keyguard is active
        if (!powerManager.isInteractive || keyguardManager.isKeyguardLocked) {
            return
        }

        val eventPkg = event.packageName?.toString()

        // Fast-path handling for TYPE_WINDOW_CONTENT_CHANGED:
        // 1. Run Anti-Tamper only if package belongs to Settings / PackageInstaller.
        // 2. Run Content Filter (Web Links, YouTube Shorts, Facebook Reels) with 220ms throttle.
        // 3. Run throttled Multi-Window visibility check (200ms).
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (!eventPkg.isNullOrBlank() && antiTamperGuard.isMonitoredPackage(eventPkg)) {
                val intercepted = inspectAndBlockTamperIfNeeded(
                    packageName = eventPkg,
                    eventType = eventType,
                    className = event.className?.toString()
                )
                if (intercepted) return
            }

            val nowElapsed = SystemClock.elapsedRealtime()
            if (!eventPkg.isNullOrBlank() &&
                nowElapsed - lastContentFilterCheckElapsedMs >= CONTENT_FILTER_THROTTLE_MS
            ) {
                lastContentFilterCheckElapsedMs = nowElapsed
                if (evaluateWebAndShortFormIfNeeded(eventPkg, event.className?.toString())) {
                    return
                }
            }

            if (nowElapsed - lastMultiWindowContentCheckElapsedMs >= MULTI_WINDOW_CONTENT_THROTTLE_MS) {
                lastMultiWindowContentCheckElapsedMs = nowElapsed
                enforceMultiWindowProtectionIfNeeded(onlyWhenMultipleAppWindows = true)
            }
            return
        }

        val rawPkg = eventPkg?.takeIf { it.isNotBlank() }
            ?: fallbackResolver.resolveRecentForegroundPackage(5_000L)
            ?: return

        val className = event.className?.toString()
        val config = stateHolder.getSecurityConfigSnapshot()

        // Strict Recents Protection: if user enters SystemUI/Launcher Recents right after using
        // a locked app, immediately revoke unlock sessions so tapping from Recents forces re-auth.
        if (
            config.isMasterProtectionEnabled &&
            config.strictRecentsProtectionEnabled &&
            stateHolder.hasConfiguredCredentials()
        ) {
            val eventTexts = event.text?.mapNotNull { it?.toString() }.orEmpty()
            val contentDesc = event.contentDescription?.toString()
            if (
                MultiWindowAndRecentsGuard.isRecentsOrOverviewEvent(
                    packageName = rawPkg,
                    className = className,
                    eventTexts = eventTexts,
                    contentDescription = contentDesc
                )
            ) {
                val prevPkg = lastObservedAppPackage
                val cameFromLockedApp = prevPkg != null &&
                    stateHolder.getLockedAppSnapshot(prevPkg)?.isLocked == true
                if (cameFromLockedApp) {
                    unlockSessionTracker.revokeAllSessions()
                }
            }
        }

        // Layer 2 Anti-Tamper Check on Settings & Package Installers
        if (antiTamperGuard.isMonitoredPackage(rawPkg)) {
            val intercepted = inspectAndBlockTamperIfNeeded(
                packageName = rawPkg,
                eventType = eventType,
                className = className
            )
            if (intercepted) return
        }

        evaluateForegroundPackage(rawPkg, className)
    }

    private fun inspectAndBlockTamperIfNeeded(
        packageName: String,
        eventType: Int,
        className: String?
    ): Boolean {
        val config = stateHolder.getSecurityConfigSnapshot()
        if (
            !config.isOnboardingCompleted ||
            !config.isMasterProtectionEnabled ||
            !stateHolder.hasConfiguredCredentials()
        ) {
            return false
        }

        if (antiTamperSessionManager.isAdminSessionUnlocked) {
            return false
        }

        if (overlayLockManager.isOverlayVisible) {
            return true
        }

        val isTampering = antiTamperGuard.shouldBlockTamperAttempt(
            packageName = packageName,
            eventType = eventType,
            eventClassName = className,
            rootNodeProvider = { runCatching { rootInActiveWindow }.getOrNull() }
        )

        if (isTampering) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            overlayLockManager.showAntiTamperOverlay(packageName)
            return true
        }
        return false
    }

    private fun evaluateForegroundPackage(packageName: String, className: String?) {
        if (isTransientSystemWindow(packageName, className)) {
            return
        }

        if (packageName == applicationContext.packageName) {
            if (className == BiometricAuthActivity::class.java.name) {
                return
            }
            if (
                className == MainActivity::class.java.name ||
                className == ManageSpaceProtectionActivity::class.java.name ||
                !overlayLockManager.isOverlayVisible
            ) {
                lastObservedAppPackage = packageName
                val config = stateHolder.getSecurityConfigSnapshot()
                unlockSessionTracker.onForegroundAppChanged(packageName, config.relockPolicy)
                if (overlayLockManager.isOverlayVisible) {
                    overlayLockManager.dismissOverlay()
                }
            }
            return
        }

        lastObservedAppPackage = packageName

        val config = stateHolder.getSecurityConfigSnapshot()
        if (!config.isMasterProtectionEnabled || !stateHolder.hasConfiguredCredentials()) {
            if (overlayLockManager.isOverlayVisible) {
                overlayLockManager.dismissOverlay()
            }
            return
        }

        unlockSessionTracker.onForegroundAppChanged(packageName, config.relockPolicy)

        val lockedApp = stateHolder.getLockedAppSnapshot(packageName)
        if (lockedApp != null && lockedApp.isLocked) {
            val alreadyUnlocked = unlockSessionTracker.isPackageCurrentlyUnlocked(
                sessionKey = packageName,
                policy = config.relockPolicy,
                timeoutMinutes = config.relockTimeoutMinutes
            )
            if (!alreadyUnlocked) {
                overlayLockManager.showLockOverlay(lockedApp)
                return
            }
        }

        // Before dismissing any active overlay (or allowing an unlocked Split-Screen half to stay open),
        // inspect all visible TYPE_APPLICATION windows via `getWindows()`!
        val multiWindowLockedApp = findVisibleUnauthorizedWindow(
            config = config,
            onlyWhenMultipleAppWindows = false
        )
        if (multiWindowLockedApp != null) {
            overlayLockManager.showLockOverlay(multiWindowLockedApp)
            return
        }

        // Check Web Browser Blocked Links, YouTube Shorts, and Facebook Reels on window transitions
        if (evaluateWebAndShortFormIfNeeded(packageName, className)) {
            return
        }

        if (overlayLockManager.isOverlayVisible) {
            // Do not dismiss a Web-Link block overlay while the user is still inside the same browser
            val isLockingWebInThisPkg = overlayLockManager.activeOverlayPackage == packageName
            if (!isLockingWebInThisPkg) {
                overlayLockManager.dismissOverlay()
            }
        }
    }

    private fun evaluateWebAndShortFormIfNeeded(
        packageName: String,
        className: String?
    ): Boolean {
        if (isTransientSystemWindow(packageName, className)) return false
        if (packageName == applicationContext.packageName) return false

        val config = stateHolder.getSecurityConfigSnapshot()
        if (!config.isMasterProtectionEnabled || !stateHolder.hasConfiguredCredentials()) {
            return false
        }

        // If the entire app itself is locked and currently covered by the lock overlay, skip tree scan
        if (overlayLockManager.isOverlayVisible) {
            return true
        }

        val effectiveWebRules = stateHolder.getEffectiveBlockedLinkRulesSnapshot()
        if (
            !webAndShortFormBlocker.shouldInspectContentEventsForPackage(
                packageName = packageName,
                config = config,
                hasBlockedWebRules = effectiveWebRules.isNotEmpty()
            )
        ) {
            return false
        }

        val decision = webAndShortFormBlocker.inspectActiveWindow(
            packageName = packageName,
            eventClassName = className,
            config = config,
            effectiveBlockedWebRules = effectiveWebRules,
            isWebRuleTemporarilyUnlocked = { rule ->
                unlockSessionTracker.isPackageCurrentlyUnlocked(
                    sessionKey = "web:$rule",
                    policy = config.relockPolicy,
                    timeoutMinutes = config.relockTimeoutMinutes
                )
            },
            rootNodeProvider = { runCatching { rootInActiveWindow }.getOrNull() }
        ) ?: return false

        return when (decision) {
            is ContentBlockDecision.BlockedShortFormFeed -> {
                if (webAndShortFormBlocker.canDispatchShortFormBackNow()) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    Toast.makeText(
                        applicationContext,
                        "VaultGuard: ${decision.featureTitle} is blocked",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                true
            }

            is ContentBlockDecision.BlockedWebUrl -> {
                if (webAndShortFormBlocker.canDispatchShortFormBackNow()) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
                overlayLockManager.showWebLinkBlockOverlay(
                    hostPackageName = decision.hostPackageName,
                    matchedRule = decision.matchedRule
                )
                true
            }
        }
    }

    private fun enforceMultiWindowProtectionIfNeeded(onlyWhenMultipleAppWindows: Boolean = false) {
        val config = stateHolder.getSecurityConfigSnapshot()
        if (!config.isMasterProtectionEnabled || !stateHolder.hasConfiguredCredentials()) {
            return
        }
        val lockedVisibleApp = findVisibleUnauthorizedWindow(
            config = config,
            onlyWhenMultipleAppWindows = onlyWhenMultipleAppWindows
        )
        if (lockedVisibleApp != null) {
            overlayLockManager.showLockOverlay(lockedVisibleApp)
        }
    }

    /**
     * Inspects all active `TYPE_APPLICATION` interactive windows via [getWindows]
     * (`flagRetrieveInteractiveWindows`) to catch locked apps visible in Split-Screen or Freeform Pop-up mode.
     */
    private fun findVisibleUnauthorizedWindow(
        config: SecurityConfig,
        onlyWhenMultipleAppWindows: Boolean
    ): LockedApp? {
        val activeWindows = runCatching { windows }.getOrNull() ?: return null
        if (activeWindows.isEmpty()) return null

        val visibleAppPackages = LinkedHashSet<String>(4)
        var appWindowCount = 0

        try {
            for (window in activeWindows) {
                if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                    appWindowCount++
                    val root = runCatching { window.root }.getOrNull()
                    try {
                        val pkg = root?.packageName?.toString()
                        if (!pkg.isNullOrBlank()) {
                            visibleAppPackages.add(pkg)
                        }
                    } finally {
                        if (root != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                            @Suppress("DEPRECATION")
                            runCatching { root.recycle() }
                        }
                    }
                }
            }
        } finally {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                activeWindows.forEach { win ->
                    @Suppress("DEPRECATION")
                    runCatching { win.recycle() }
                }
            }
        }

        if (onlyWhenMultipleAppWindows && appWindowCount < 2) {
            return null
        }

        return MultiWindowAndRecentsGuard.findUnauthorizedLockedWindow(
            visibleApplicationPackages = visibleAppPackages,
            ownPackageName = applicationContext.packageName,
            lookupLockedApp = stateHolder::getLockedAppSnapshot,
            isPackageUnlocked = { pkg ->
                unlockSessionTracker.isPackageCurrentlyUnlocked(
                    sessionKey = pkg,
                    policy = config.relockPolicy,
                    timeoutMinutes = config.relockTimeoutMinutes
                )
            }
        )
    }

    private fun isTransientSystemWindow(packageName: String, className: String?): Boolean {
        if (packageName in TRANSIENT_SYSTEM_PACKAGES) return true
        if (packageName in getInputMethodPackages()) return true
        if (className != null && className.contains("biometric", ignoreCase = true)) {
            return true
        }
        return false
    }

    private fun getInputMethodPackages(): Set<String> {
        val now = System.currentTimeMillis()
        if (now - lastImeCacheRefreshMs > IME_CACHE_TTL_MS) {
            refreshInputMethodPackages()
        }
        return cachedImePackages
    }

    private fun refreshInputMethodPackages() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        cachedImePackages = imm?.enabledInputMethodList
            ?.mapNotNull { it.packageName }
            ?.toSet()
            .orEmpty()
        lastImeCacheRefreshMs = System.currentTimeMillis()
    }

    private fun registerScreenReceiver() {
        if (isReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenStateReceiver, filter)
        }
        isReceiverRegistered = true
    }

    private fun unregisterScreenReceiver() {
        if (!isReceiverRegistered) return
        runCatching { unregisterReceiver(screenStateReceiver) }
        isReceiverRegistered = false
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        stateHolder.isAccessibilityServiceRunning = false
        overlayLockManager.dismissOverlay()
        unregisterScreenReceiver()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stateHolder.isAccessibilityServiceRunning = false
        overlayLockManager.dismissOverlay()
        unregisterScreenReceiver()
        super.onDestroy()
    }

    companion object {
        private const val IME_CACHE_TTL_MS = 60_000L
        private const val MULTI_WINDOW_CONTENT_THROTTLE_MS = 200L
        private const val CONTENT_FILTER_THROTTLE_MS = 220L

        private val TRANSIENT_SYSTEM_PACKAGES = setOf(
            "com.android.systemui",
            "com.samsung.android.biometrics.app.setting",
            "com.samsung.android.app.cocktailbarservice",
            "com.samsung.android.HoneyBoard"
        )
    }
}
