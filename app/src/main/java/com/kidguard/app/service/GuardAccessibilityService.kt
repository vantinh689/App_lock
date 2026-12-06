package com.kidguard.app.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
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
    private val mainHandler = Handler(Looper.getMainLooper())

    private var launcherPackages: Set<String> = emptySet()
    private var imePackages: Set<String> = emptySet()

    private var lastContentCheckElapsed = 0L
    private var lastShortsBackElapsed = 0L
    private var lastLoggedKey: String? = null
    private var lastLoggedTime = 0L

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                UnlockSessionManager.lockAllNow()
                overlayManager.dismiss()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = GuardPrefs(this)
        overlayManager = LockOverlayManager(
            context = this,
            prefs = prefs,
            onGoHome = {
                overlayManager.dismiss()
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        )
        refreshExemptPackages()
        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        isRunning = true
    }

    private fun refreshExemptPackages() {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        launcherPackages = packageManager.queryIntentActivities(homeIntent, PackageManager.MATCH_ALL)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()

        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imePackages = imm?.enabledInputMethodList?.map { it.packageName }?.toSet() ?: emptySet()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return

        // Always exempt KidGuard itself, SystemUI, launchers, and keyboards
        if (isExemptSystemPackage(pkg)) return

        if (!prefs.isProtectionEnabled || !prefs.hasPin()) {
            overlayManager.dismiss()
            return
        }

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (overlayManager.isShowing && overlayManager.currentBlockedPackage != pkg) {
                overlayManager.dismiss()
            }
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
                handleSettingsEvent(pkg, event)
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

        // 3. Study Mode: only allow study whitelist apps
        if (prefs.isStudyModeActive()) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                !prefs.getStudyAllowedPackages().contains(pkg)
            ) {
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
            val isBrowser = pkg in GuardPrefs.KNOWN_BROWSER_PACKAGES
            if (prefs.isPackageBlocked(pkg) || isBrowser) {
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
        val isKnownBrowser = pkg in GuardPrefs.KNOWN_BROWSER_PACKAGES
        if (isKnownBrowser) {
            handleBrowserEvent(pkg, event)
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (prefs.isPackageBlocked(pkg)) {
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

    private fun isExemptSystemPackage(pkg: String): Boolean {
        return pkg == packageName ||
            pkg == "com.android.systemui" ||
            pkg == "android" ||
            pkg in launcherPackages ||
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
        }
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

    private fun handleSettingsEvent(pkg: String, event: AccessibilityEvent) {
        if (prefs.protectSettings) {
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                triggerLock(
                    packageName = pkg,
                    appLabel = "Cài đặt hệ thống",
                    reason = "Cài đặt hệ thống đang được phụ huynh bảo vệ",
                    logDetail = "Cài đặt hệ thống ($pkg)"
                )
            }
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            now - lastContentCheckElapsed < CONTENT_CHECK_THROTTLE_MS
        ) {
            return
        }
        lastContentCheckElapsed = now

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

    private fun handleBrowserEvent(pkg: String, event: AccessibilityEvent) {
        val browserMode = prefs.browserMode
        val isBrowserBlocked = prefs.isPackageBlocked(pkg)

        if (browserMode == GuardPrefs.BROWSER_MODE_BLOCK_ALL) {
            if (isBrowserBlocked) {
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

        // BROWSER_MODE_YOUTUBE_ONLY: check URL bar against blocked domains list
        val now = SystemClock.elapsedRealtime()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            now - lastContentCheckElapsed < CONTENT_CHECK_THROTTLE_MS
        ) {
            return
        }
        lastContentCheckElapsed = now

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
        overlayManager.dismiss()
        try {
            unregisterReceiver(screenOffReceiver)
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
