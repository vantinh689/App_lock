package com.kidguard.app.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.data.UnlockSessionManager
import com.kidguard.app.overlay.LockOverlayManager

class GuardAccessibilityService : AccessibilityService() {

    private lateinit var prefs: GuardPrefs
    private lateinit var overlayManager: LockOverlayManager
    private lateinit var keyguardManager: KeyguardManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var launcherPackages: Set<String> = emptySet()
    private var imePackages: Set<String> = emptySet()
    private var browserPackages: Set<String> = GuardPrefs.KNOWN_BROWSER_PACKAGES

    private var currentForegroundPackage: String? = null
    private var isScreenInteractive: Boolean = true

    private var lastContentCheckElapsed = 0L
    private var lastShortsBackElapsed = 0L
    private var lastLoggedKey: String? = null
    private var lastLoggedTime = 0L

    private val expiryCheckRunnable = Runnable {
        recheckCurrentForegroundApp()
        scheduleNextExpiryCheck()
    }

    private val periodicScheduleRunnable = object : Runnable {
        override fun run() {
            if (isScreenInteractive) {
                recheckCurrentForegroundApp()
                mainHandler.postDelayed(this, PERIODIC_SCHEDULE_CHECK_MS)
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    mainHandler.removeCallbacks(periodicScheduleRunnable)
                    UnlockSessionManager.onScreenOff()
                    overlayManager.dismiss()
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                    if (isSystemKeyguardLocked()) {
                        // Device is still on the Android lock screen (pattern/biometric/password)
                        overlayManager.dismiss()
                    } else {
                        mainHandler.removeCallbacks(periodicScheduleRunnable)
                        mainHandler.postDelayed(periodicScheduleRunnable, 300L)
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    // User just unlocked the Android lock screen -> re-evaluate foreground app now
                    isScreenInteractive = true
                    mainHandler.removeCallbacks(periodicScheduleRunnable)
                    mainHandler.postDelayed({
                        recheckCurrentForegroundApp()
                        mainHandler.postDelayed(periodicScheduleRunnable, PERIODIC_SCHEDULE_CHECK_MS)
                    }, 150L)
                }
            }
        }
    }

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshDynamicPackages()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = GuardPrefs(this)
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        overlayManager = LockOverlayManager(
            context = this,
            prefs = prefs,
            onGoHome = {
                overlayManager.dismiss()
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        )

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = pm?.isInteractive ?: true

        refreshDynamicPackages()

        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, screenFilter)

        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        registerReceiver(packageChangeReceiver, pkgFilter)

        UnlockSessionManager.onSessionChanged = {
            mainHandler.post {
                scheduleNextExpiryCheck()
                recheckCurrentForegroundApp()
            }
        }

        scheduleNextExpiryCheck()
        if (isScreenInteractive) {
            mainHandler.postDelayed(periodicScheduleRunnable, PERIODIC_SCHEDULE_CHECK_MS)
        }
        isRunning = true
    }

    private fun refreshDynamicPackages() {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        launcherPackages = packageManager.queryIntentActivities(homeIntent, PackageManager.MATCH_ALL)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()

        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imePackages = imm?.enabledInputMethodList?.map { it.packageName }?.toSet() ?: emptySet()

        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        val detectedBrowsers = packageManager
            .queryIntentActivities(webIntent, PackageManager.MATCH_ALL)
            .mapNotNull { it.activityInfo?.packageName }
            .filter { it != GuardPrefs.YOUTUBE_PACKAGE }
            .toSet()

        browserPackages = GuardPrefs.KNOWN_BROWSER_PACKAGES + detectedBrowsers
    }

    private fun scheduleNextExpiryCheck() {
        mainHandler.removeCallbacks(expiryCheckRunnable)
        val nextDelay = UnlockSessionManager.nextTimedExpiryDelayMs()
        if (nextDelay != null) {
            mainHandler.postDelayed(expiryCheckRunnable, nextDelay + 150L)
        }
    }

    private fun isSystemKeyguardLocked(): Boolean {
        return keyguardManager.isKeyguardLocked || keyguardManager.isDeviceLocked
    }

    private fun recheckCurrentForegroundApp() {
        if (!isScreenInteractive || isSystemKeyguardLocked()) {
            if (overlayManager.isShowing) overlayManager.dismiss()
            return
        }
        val activePkg = rootInActiveWindow?.packageName?.toString() ?: currentForegroundPackage ?: return
        if (isTransientSystemPackage(activePkg) || activePkg in launcherPackages || activePkg == packageName) {
            return
        }
        evaluatePackage(activePkg, event = null, forceCheck = true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Never intercept or show overlay while Android Keyguard (biometric/pattern/password) is locked
        if (isSystemKeyguardLocked()) {
            if (overlayManager.isShowing) {
                overlayManager.dismiss()
            }
            return
        }

        if (event == null) return
        val pkg = event.packageName?.toString() ?: return

        // Never dismiss overlay on SystemUI (notification shade) or keyboards
        if (isTransientSystemPackage(pkg)) return

        // Dismiss overlay cleanly when user navigates to Home launcher or KidGuard itself
        if (pkg in launcherPackages || pkg == packageName) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                currentForegroundPackage = pkg
                if (overlayManager.isShowing) {
                    overlayManager.dismiss()
                }
            }
            return
        }

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            currentForegroundPackage = pkg
            if (overlayManager.isShowing && overlayManager.currentBlockedPackage != pkg) {
                overlayManager.dismiss()
            }
        }

        evaluatePackage(pkg, event = event, forceCheck = false)
    }

    private fun evaluatePackage(pkg: String, event: AccessibilityEvent?, forceCheck: Boolean) {
        if (!prefs.isProtectionEnabled || !prefs.hasPin()) {
            overlayManager.dismiss()
            return
        }

        // 1. Always protect KidGuard against uninstall / tampering first
        if (pkg in PACKAGE_INSTALLER_PACKAGES) {
            if (!UnlockSessionManager.isTemporarilyUnlocked(pkg)) {
                handlePackageInstallerEvent(pkg)
            }
            return
        }
        if (pkg == GuardPrefs.SETTINGS_PACKAGE) {
            if (!UnlockSessionManager.isTemporarilyUnlocked(pkg)) {
                handleSettingsEvent(pkg, event, forceCheck)
            }
            return
        }

        // 2. If temporarily unlocked by parent, allow — EXCEPT YouTube Shorts blocker if enabled
        if (UnlockSessionManager.isTemporarilyUnlocked(pkg)) {
            if (overlayManager.isShowing && overlayManager.currentBlockedPackage == pkg) {
                overlayManager.dismiss()
            }
            if (pkg == GuardPrefs.YOUTUBE_PACKAGE && prefs.blockYouTubeShorts) {
                checkAndBlockYouTubeShorts()
            }
            return
        }

        val isStateChanged = forceCheck || event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED

        // 3. Study Mode: only allow study whitelist apps
        if (prefs.isStudyModeActive()) {
            if (!prefs.getStudyAllowedPackages().contains(pkg) && shouldEvaluateContentOrState(isStateChanged)) {
                val appLabel = resolveAppLabel(pkg)
                val rem = prefs.studyModeRemainingMinutes()
                triggerLock(
                    packageName = pkg,
                    appLabel = "📚 Đang trong Giờ học",
                    reason = "$appLabel tạm khóa trong giờ học (còn ~$rem phút)",
                    logDetail = "Giờ học chặn $appLabel"
                )
            }
            return
        }

        // 4. Bedtime Schedule: lock all blocked apps & browsers during sleep hours
        if (prefs.isWithinBedtimeNow()) {
            val isBrowser = pkg in browserPackages
            if ((prefs.isPackageBlocked(pkg) || isBrowser) && shouldEvaluateContentOrState(isStateChanged)) {
                val appLabel = resolveAppLabel(pkg)
                triggerLock(
                    packageName = pkg,
                    appLabel = "🌙 Giờ đi ngủ (${prefs.formatBedtimeRange()})",
                    reason = "$appLabel tạm khóa trong giờ đi ngủ",
                    logDetail = "Giờ ngủ chặn $appLabel"
                )
                return
            }
        }

        // 5. Standard App & Browser/Domain Blocking
        val isKnownBrowser = pkg in browserPackages
        if (isKnownBrowser) {
            handleBrowserEvent(pkg, event, forceCheck)
        } else if (prefs.isPackageBlocked(pkg)) {
            if (shouldEvaluateContentOrState(isStateChanged)) {
                val appLabel = resolveAppLabel(pkg)
                triggerLock(
                    packageName = pkg,
                    appLabel = appLabel,
                    reason = "Ứng dụng này đang được phụ huynh khóa",
                    logDetail = "$appLabel ($pkg)"
                )
            }
        } else if (pkg == GuardPrefs.YOUTUBE_PACKAGE && prefs.blockYouTubeShorts) {
            checkAndBlockYouTubeShorts()
        }
    }

    private fun shouldEvaluateContentOrState(isStateChanged: Boolean): Boolean {
        if (isStateChanged) return true
        val now = SystemClock.elapsedRealtime()
        if (now - lastContentCheckElapsed < CONTENT_CHECK_THROTTLE_MS) return false
        lastContentCheckElapsed = now
        return true
    }

    private fun isTransientSystemPackage(pkg: String): Boolean {
        return pkg == "com.android.systemui" ||
            pkg == "android" ||
            pkg == "com.android.keyguard" ||
            pkg == "com.samsung.android.app.aodservice" ||
            pkg.startsWith("com.samsung.android.biometrics") ||
            pkg.startsWith("com.google.android.biometric") ||
            pkg in imePackages
    }

    private fun checkAndBlockYouTubeShorts() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastShortsBackElapsed < SHORTS_BACK_COOLDOWN_MS) return
        if (now - lastContentCheckElapsed < CONTENT_CHECK_THROTTLE_MS) return
        lastContentCheckElapsed = now

        val root = rootInActiveWindow ?: return
        val isShortsVisible = YOUTUBE_SHORTS_VIEW_IDS.any { id ->
            !root.findAccessibilityNodeInfosByViewId(id).isNullOrEmpty()
        } || isSelectedShortsTab(root, depth = 0)

        if (isShortsVisible) {
            lastShortsBackElapsed = now
            performGlobalAction(GLOBAL_ACTION_BACK)
            prefs.appendBlockLog("Đã chặn YouTube Shorts")
            mainHandler.post {
                Toast.makeText(
                    applicationContext,
                    "KidGuard: YouTube Shorts đang bị chặn",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun isSelectedShortsTab(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 7) return false
        if (node.isSelected) {
            val desc = node.contentDescription?.toString()?.trim()?.lowercase()
            val text = node.text?.toString()?.trim()?.lowercase()
            if (desc == "shorts" || text == "shorts") {
                return true
            }
        }
        for (i in 0 until node.childCount) {
            if (isSelectedShortsTab(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    private fun handlePackageInstallerEvent(pkg: String) {
        val root = rootInActiveWindow ?: return
        if (windowContainsAnyKeyword(root, KIDGUARD_TAMPER_KEYWORDS)) {
            triggerLock(
                packageName = pkg,
                appLabel = "Bảo vệ KidGuard",
                reason = "Nhập mã PIN phụ huynh để gỡ cài đặt KidGuard",
                logDetail = "Chặn gỡ cài đặt KidGuard ($pkg)"
            )
        }
    }

    private fun handleSettingsEvent(pkg: String, event: AccessibilityEvent?, forceCheck: Boolean) {
        val isStateChanged = forceCheck || event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (prefs.protectSettings) {
            if (shouldEvaluateContentOrState(isStateChanged)) {
                triggerLock(
                    packageName = pkg,
                    appLabel = "Cài đặt hệ thống",
                    reason = "Cài đặt hệ thống đang được phụ huynh bảo vệ",
                    logDetail = "Cài đặt hệ thống ($pkg)"
                )
            }
            return
        }

        if (!shouldEvaluateContentOrState(isStateChanged)) return

        val root = rootInActiveWindow ?: return
        if (windowContainsAnyKeyword(root, KIDGUARD_TAMPER_KEYWORDS)) {
            triggerLock(
                packageName = pkg,
                appLabel = "Bảo vệ KidGuard",
                reason = "Cần mã PIN phụ huynh để thay đổi quyền hoặc gỡ KidGuard",
                logDetail = "Chặn tắt quyền / gỡ KidGuard trong Cài đặt"
            )
        }
    }

    private fun handleBrowserEvent(pkg: String, event: AccessibilityEvent?, forceCheck: Boolean) {
        val browserMode = prefs.browserMode
        val isBrowserBlocked = prefs.isPackageBlocked(pkg)
        val isStateChanged = forceCheck || event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED

        if (browserMode == GuardPrefs.BROWSER_MODE_BLOCK_ALL) {
            if (isBrowserBlocked && shouldEvaluateContentOrState(isStateChanged)) {
                val appLabel = resolveAppLabel(pkg)
                triggerLock(
                    packageName = pkg,
                    appLabel = appLabel,
                    reason = "Trình duyệt web đang bị khóa bởi phụ huynh",
                    logDetail = "$appLabel (chặn trình duyệt)"
                )
            }
            return
        }

        if (!shouldEvaluateContentOrState(isStateChanged)) return

        val root = rootInActiveWindow ?: return
        val detectedUrl = extractBrowserUrl(root, pkg) ?: return
        val matchedDomain = findMatchedBlockedDomain(detectedUrl)
        if (matchedDomain != null) {
            val appLabel = resolveAppLabel(pkg)
            triggerLock(
                packageName = pkg,
                appLabel = "$appLabel • Web bị chặn",
                reason = "Phát hiện truy cập trang bị chặn ($matchedDomain)",
                logDetail = "$appLabel → $matchedDomain"
            )
        }
    }

    private fun findMatchedBlockedDomain(rawUrl: String): String? {
        val lower = rawUrl.lowercase().trim()
        return prefs.getBlockedDomains().firstOrNull { domain ->
            domain.isNotEmpty() && lower.contains(domain)
        }
    }

    private fun triggerLock(
        packageName: String,
        appLabel: String,
        reason: String,
        logDetail: String
    ) {
        val now = SystemClock.elapsedRealtime()
        val key = "$packageName|$logDetail"
        if (lastLoggedKey != key || now - lastLoggedTime > 10_000L) {
            prefs.appendBlockLog(logDetail)
            lastLoggedKey = key
            lastLoggedTime = now
        }
        overlayManager.show(packageName, appLabel, reason)
    }

    private fun extractBrowserUrl(root: AccessibilityNodeInfo, pkg: String): String? {
        val viewIds = BROWSER_URL_BAR_IDS[pkg] ?: GENERIC_URL_BAR_IDS
        for (viewId in viewIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(viewId)
            if (!nodes.isNullOrEmpty()) {
                for (node in nodes) {
                    val text = node.text?.toString()?.trim()
                    if (!text.isNullOrEmpty()) return text
                }
            }
        }
        return findUrlInTree(root, depth = 0)
    }

    private fun findUrlInTree(node: AccessibilityNodeInfo?, depth: Int): String? {
        if (node == null || depth > 6) return null
        val cls = node.className?.toString() ?: ""
        if (cls.endsWith("EditText")) {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrEmpty() && (text.contains(".") || text.startsWith("http"))) {
                return text
            }
        }
        for (i in 0 until node.childCount) {
            val found = findUrlInTree(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun windowContainsAnyKeyword(
        node: AccessibilityNodeInfo?,
        keywords: List<String>,
        depth: Int = 0
    ): Boolean {
        if (node == null || depth > 8) return false
        val text = node.text?.toString()?.lowercase()
        val desc = node.contentDescription?.toString()?.lowercase()
        for (kw in keywords) {
            if ((text != null && text.contains(kw)) || (desc != null && desc.contains(kw))) {
                return true
            }
        }
        for (i in 0 until node.childCount) {
            if (windowContainsAnyKeyword(node.getChild(i), keywords, depth + 1)) {
                return true
            }
        }
        return false
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }

    override fun onInterrupt() {
        overlayManager.dismiss()
    }

    override fun onDestroy() {
        isRunning = false
        UnlockSessionManager.onSessionChanged = null
        mainHandler.removeCallbacksAndMessages(null)
        overlayManager.dismiss()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: IllegalArgumentException) {
        }
        try {
            unregisterReceiver(packageChangeReceiver)
        } catch (_: IllegalArgumentException) {
        }
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        private const val CONTENT_CHECK_THROTTLE_MS = 250L
        private const val SHORTS_BACK_COOLDOWN_MS = 1200L
        private const val PERIODIC_SCHEDULE_CHECK_MS = 15_000L

        private val PACKAGE_INSTALLER_PACKAGES = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller"
        )

        private val KIDGUARD_TAMPER_KEYWORDS = listOf(
            "kidguard",
            "com.kidguard.app"
        )

        private val YOUTUBE_SHORTS_VIEW_IDS = listOf(
            "com.google.android.youtube:id/reel_recycler",
            "com.google.android.youtube:id/reel_player_page_container",
            "com.google.android.youtube:id/reel_watch_fragment_root",
            "com.google.android.youtube:id/reel_watch_player",
            "com.google.android.youtube:id/reel_progress_bar"
        )

        private val BROWSER_URL_BAR_IDS = mapOf(
            "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
            "com.chrome.beta" to listOf("com.chrome.beta:id/url_bar"),
            "com.chrome.dev" to listOf("com.chrome.dev:id/url_bar"),
            "com.sec.android.app.sbrowser" to listOf(
                "com.sec.android.app.sbrowser:id/location_bar_edit_text"
            ),
            "com.sec.kidsplat.kidsbrowser" to listOf(
                "com.sec.kidsplat.kidsbrowser:id/url_bar",
                "com.sec.kidsplat.kidsbrowser:id/location_bar_edit_text"
            ),
            "org.mozilla.firefox" to listOf(
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox:id/url_bar_title"
            ),
            "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
            "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
            "com.brave.browser" to listOf("com.brave.browser:id/url_bar"),
            "com.coccoc.trinhduyet" to listOf("com.coccoc.trinhduyet:id/url_bar"),
            "com.duckduckgo.mobile.android" to listOf(
                "com.duckduckgo.mobile.android:id/omnibarTextInput"
            )
        )

        private val GENERIC_URL_BAR_IDS = listOf(
            "com.android.chrome:id/url_bar"
        )
    }
}
