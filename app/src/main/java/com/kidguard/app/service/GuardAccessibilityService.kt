package com.kidguard.app.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.data.TimeAndQuotaPolicy
import com.kidguard.app.data.UnlockSessionManager
import com.kidguard.app.data.UsageStatsHelper
import com.kidguard.app.overlay.LockOverlayManager
import com.kidguard.app.receiver.BootCompletedReceiver
import com.kidguard.app.security.DomainMatcher
import com.kidguard.app.ui.BiometricUnlockActivity
import java.util.Locale

class GuardAccessibilityService : AccessibilityService() {

    private data class LockDecision(
        val packageName: String,
        val title: String,
        val reason: String,
        val logDetail: String
    )

    private data class CandidateWindow(
        val packageName: String,
        val root: AccessibilityNodeInfo?,
        val isPictureInPicture: Boolean,
        val isActive: Boolean
    )

    private lateinit var prefs: GuardPrefs
    private lateinit var overlayManager: LockOverlayManager
    private lateinit var keyguardManager: KeyguardManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var launcherPackages: Set<String> = emptySet()
    private var imePackages: Set<String> = emptySet()
    private var browserPackages: Set<String> = GuardPrefs.KNOWN_BROWSER_PACKAGES

    private var currentForegroundPackage: String? = null
    private var isScreenInteractive: Boolean = true
    private var pipCollapsingUntilElapsed: Long = 0L

    private var lastContentCheckElapsed = 0L
    private var lastSystemUiCheckElapsed = 0L
    private var lastSystemUiBackElapsed = 0L
    private var lastShortsBackElapsed = 0L
    private var lastLoggedKey: String? = null
    private var lastLoggedTime = 0L

    private val expiryCheckRunnable = Runnable {
        inspectVisibleWindows(triggerPkg = null, event = null, forceCheck = true)
        scheduleNextExpiryCheck()
    }

    private val periodicScheduleRunnable = object : Runnable {
        override fun run() {
            if (isScreenInteractive) {
                inspectVisibleWindows(triggerPkg = null, event = null, forceCheck = true)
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
                        overlayManager.dismiss()
                    } else {
                        mainHandler.removeCallbacks(periodicScheduleRunnable)
                        mainHandler.postDelayed(periodicScheduleRunnable, 300L)
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    mainHandler.removeCallbacks(periodicScheduleRunnable)
                    mainHandler.postDelayed({
                        inspectVisibleWindows(triggerPkg = null, event = null, forceCheck = true)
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
        instanceRef = this
        prefs = GuardPrefs(this)
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        overlayManager = LockOverlayManager(
            context = this,
            prefs = prefs,
            onGoHome = {
                exitBlockedWindowsToHome()
            }
        )

        BootCompletedReceiver.cancelBootAlertNotification(this)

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
                inspectVisibleWindows(triggerPkg = null, event = null, forceCheck = true)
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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Never intercept or show overlay while Android Keyguard or BiometricUnlockActivity is active
        if (isSystemKeyguardLocked() || BiometricUnlockActivity.isAuthenticating) {
            if (overlayManager.isShowing) {
                overlayManager.dismiss()
            }
            return
        }

        if (event == null) return
        val pkg = event.packageName?.toString() ?: return

        // Anti-Tamper on SystemUI (Guest / Multi-User Switcher in Quick Settings)
        if (pkg == SYSTEM_UI_PACKAGE) {
            handleSystemUiTamperIfNeeded(event)
            return
        }

        if (isTransientSystemPackage(pkg)) return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            pkg != packageName
        ) {
            currentForegroundPackage = pkg
        }

        inspectVisibleWindows(triggerPkg = pkg, event = event, forceCheck = false)
    }

    private fun inspectVisibleWindows(
        triggerPkg: String?,
        event: AccessibilityEvent?,
        forceCheck: Boolean
    ) {
        if (!isScreenInteractive || isSystemKeyguardLocked() || BiometricUnlockActivity.isAuthenticating) {
            if (overlayManager.isShowing) overlayManager.dismiss()
            return
        }

        if (!prefs.isProtectionEnabled || !prefs.hasPin()) {
            if (overlayManager.isShowing) overlayManager.dismiss()
            return
        }

        if (SystemClock.elapsedRealtime() < pipCollapsingUntilElapsed) {
            return
        }

        val isStateChanged = forceCheck || event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val contentSlotGranted = if (isStateChanged) {
            true
        } else {
            val now = SystemClock.elapsedRealtime()
            if (now - lastContentCheckElapsed >= CONTENT_CHECK_THROTTLE_MS) {
                lastContentCheckElapsed = now
                true
            } else {
                false
            }
        }

        val rawWindows = try {
            windows
        } catch (_: Exception) {
            emptyList()
        }

        val hasSplitDivider = rawWindows.any {
            it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER
        }

        val candidateWindows = ArrayList<CandidateWindow>(4)
        for (win in rawWindows) {
            if (win.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = win.root
            val winPkg = root?.packageName?.toString() ?: continue
            if (winPkg == packageName || isTransientSystemPackage(winPkg)) continue
            candidateWindows.add(
                CandidateWindow(
                    packageName = winPkg,
                    root = root,
                    isPictureInPicture = win.isInPictureInPictureMode,
                    isActive = win.isActive
                )
            )
        }

        // Fallback when window list is momentarily unavailable during transition
        if (candidateWindows.isEmpty()) {
            val fallbackRoot = rootInActiveWindow
            val fallbackPkg = triggerPkg
                ?: fallbackRoot?.packageName?.toString()
                ?: currentForegroundPackage
            if (fallbackPkg != null && fallbackPkg != packageName && !isTransientSystemPackage(fallbackPkg)) {
                candidateWindows.add(
                    CandidateWindow(
                        packageName = fallbackPkg,
                        root = if (fallbackRoot?.packageName?.toString() == fallbackPkg) fallbackRoot else null,
                        isPictureInPicture = false,
                        isActive = true
                    )
                )
            }
        }

        for (win in candidateWindows) {
            if (win.packageName in launcherPackages) continue
            val decision = evaluateCandidateWindow(
                pkg = win.packageName,
                windowRoot = win.root,
                evaluateTreeAllowed = contentSlotGranted
            )
            if (decision != null) {
                val effectiveReason = if (win.isPictureInPicture) {
                    "${decision.reason} (cửa sổ thu nhỏ PiP)"
                } else if (hasSplitDivider) {
                    "${decision.reason} (chia đôi màn hình)"
                } else {
                    decision.reason
                }
                triggerLock(
                    packageName = decision.packageName,
                    appLabel = decision.title,
                    reason = effectiveReason,
                    logDetail = decision.logDetail
                )
                return
            }
        }

        // No violating application window is visible -> dismiss overlay cleanly if needed
        if (overlayManager.isShowing) {
            val navigatedHomeOrKidGuard = triggerPkg != null &&
                (triggerPkg in launcherPackages || triggerPkg == packageName)
            val blockedStillPresent = candidateWindows.any {
                it.packageName == overlayManager.currentBlockedPackage
            }
            if (navigatedHomeOrKidGuard || !blockedStillPresent || isStateChanged) {
                overlayManager.dismiss()
            }
        }
    }

    private fun evaluateCandidateWindow(
        pkg: String,
        windowRoot: AccessibilityNodeInfo?,
        evaluateTreeAllowed: Boolean
    ): LockDecision? {
        // 1. Anti-Tamper: Package Installers, Settings, and OEM Security / App Managers
        if (pkg in PACKAGE_INSTALLER_PACKAGES) {
            if (!UnlockSessionManager.isTemporarilyUnlocked(pkg) &&
                !UnlockSessionManager.isTemporarilyUnlocked(GuardPrefs.SETTINGS_PACKAGE)
            ) {
                val root = windowRoot ?: rootInActiveWindow
                if (root != null && windowContainsAnyKeyword(root, KIDGUARD_TAMPER_KEYWORDS)) {
                    return LockDecision(
                        packageName = GuardPrefs.SETTINGS_PACKAGE,
                        title = "Bảo vệ KidGuard",
                        reason = "Nhập mã PIN phụ huynh để gỡ cài đặt KidGuard",
                        logDetail = "Chặn gỡ cài đặt KidGuard ($pkg)"
                    )
                }
            }
            return null
        }

        if (pkg == GuardPrefs.SETTINGS_PACKAGE) {
            if (!UnlockSessionManager.isTemporarilyUnlocked(GuardPrefs.SETTINGS_PACKAGE)) {
                if (prefs.protectSettings) {
                    return LockDecision(
                        packageName = GuardPrefs.SETTINGS_PACKAGE,
                        title = "Cài đặt hệ thống",
                        reason = "Cài đặt hệ thống đang được phụ huynh bảo vệ",
                        logDetail = "Cài đặt hệ thống ($pkg)"
                    )
                }
                if (evaluateTreeAllowed) {
                    val root = windowRoot ?: rootInActiveWindow
                    if (root != null && windowContainsAnyKeyword(root, KIDGUARD_TAMPER_KEYWORDS)) {
                        return LockDecision(
                            packageName = GuardPrefs.SETTINGS_PACKAGE,
                            title = "Bảo vệ KidGuard",
                            reason = "Cần mã PIN phụ huynh để thay đổi quyền hoặc gỡ KidGuard",
                            logDetail = "Chặn tắt quyền / gỡ KidGuard trong Cài đặt"
                        )
                    }
                }
            }
            return null
        }

        if (pkg in OEM_SECURITY_PACKAGES) {
            if (!UnlockSessionManager.isTemporarilyUnlocked(pkg) &&
                !UnlockSessionManager.isTemporarilyUnlocked(GuardPrefs.SETTINGS_PACKAGE) &&
                evaluateTreeAllowed
            ) {
                val root = windowRoot ?: rootInActiveWindow
                if (root != null) {
                    val mentionsKidGuard = windowContainsAnyKeyword(root, KIDGUARD_TAMPER_KEYWORDS)
                    val mentionsDangerAction = windowContainsAnyKeyword(root, APP_INFO_DANGER_KEYWORDS) ||
                        APP_INFO_DANGER_VIEW_IDS.any { !root.findAccessibilityNodeInfosByViewId(it).isNullOrEmpty() }
                    if (mentionsKidGuard && mentionsDangerAction) {
                        return LockDecision(
                            packageName = GuardPrefs.SETTINGS_PACKAGE,
                            title = "Bảo vệ KidGuard",
                            reason = "Cần mã PIN phụ huynh để buộc dừng hoặc xóa dữ liệu KidGuard",
                            logDetail = "Chặn can thiệp KidGuard trên trình quản lý hệ thống ($pkg)"
                        )
                    }
                    if (prefs.protectSettings && windowContainsAnyKeyword(root, MULTI_USER_PHRASE_KEYWORDS)) {
                        return LockDecision(
                            packageName = GuardPrefs.SETTINGS_PACKAGE,
                            title = "Bảo vệ tài khoản",
                            reason = "Không cho phép chuyển sang tài khoản Khách khi chưa nhập PIN phụ huynh",
                            logDetail = "Chặn chuyển người dùng ($pkg)"
                        )
                    }
                }
            }
            return null
        }

        // 2. Temporary Parent Unlock (except YouTube Shorts blocker if enabled)
        if (UnlockSessionManager.isTemporarilyUnlocked(pkg)) {
            if (pkg == GuardPrefs.YOUTUBE_PACKAGE && prefs.blockYouTubeShorts && evaluateTreeAllowed) {
                checkAndBlockYouTubeShorts(windowRoot ?: rootInActiveWindow)
            }
            return null
        }

        // 3. Study Mode: only allow study whitelist apps
        if (prefs.isStudyModeActive()) {
            if (!prefs.getStudyAllowedPackages().contains(pkg)) {
                val appLabel = resolveAppLabel(pkg)
                val rem = prefs.studyModeRemainingMinutes()
                return LockDecision(
                    packageName = pkg,
                    title = "📚 Đang trong Giờ học",
                    reason = "$appLabel tạm khóa trong giờ học (còn ~$rem phút)",
                    logDetail = "Giờ học chặn $appLabel"
                )
            }
        }

        // 4. Bedtime Schedule: lock all blocked apps & browsers during sleep hours
        if (prefs.isWithinBedtimeNow()) {
            val isBrowser = pkg in browserPackages
            if (prefs.isPackageBlocked(pkg) || isBrowser) {
                val appLabel = resolveAppLabel(pkg)
                return LockDecision(
                    packageName = pkg,
                    title = "🌙 Giờ đi ngủ (${prefs.formatBedtimeRange()})",
                    reason = "$appLabel tạm khóa trong giờ đi ngủ",
                    logDetail = "Giờ ngủ chặn $appLabel"
                )
            }
        }

        // 5. Daily Screen Time Quota (30s RAM cache, exempts launchers, system & study apps)
        val quotaMinutes = prefs.dailyQuotaMinutes
        if (quotaMinutes > 0 && UsageStatsHelper.hasUsageStatsPermission(this)) {
            val usageMap = UsageStatsHelper.getCachedTodayUsageMs(this, forceRefresh = false)
            val exemptSet = buildQuotaExemptPackages()
            val studySet = prefs.getStudyAllowedPackages()
            if (TimeAndQuotaPolicy.isDailyQuotaExceeded(
                    quotaMinutes = quotaMinutes,
                    candidatePkg = pkg,
                    usageMsByPkg = usageMap,
                    exemptPackages = exemptSet,
                    studyAllowedPackages = studySet
                )
            ) {
                val appLabel = resolveAppLabel(pkg)
                return LockDecision(
                    packageName = pkg,
                    title = "⏳ Hết giờ giải trí hôm nay",
                    reason = TimeAndQuotaPolicy.formatQuotaExceededReason(quotaMinutes),
                    logDetail = "Hết hạn mức ${quotaMinutes}p ($appLabel)"
                )
            }
        }

        // 6. Standard App, Browser, Custom Tab & In-App WebView Blocking
        val isKnownBrowser = pkg in browserPackages
        if (isKnownBrowser) {
            if (prefs.browserMode == GuardPrefs.BROWSER_MODE_BLOCK_ALL && prefs.isPackageBlocked(pkg)) {
                val appLabel = resolveAppLabel(pkg)
                return LockDecision(
                    packageName = pkg,
                    title = appLabel,
                    reason = "Trình duyệt web đang bị khóa bởi phụ huynh",
                    logDetail = "$appLabel (chặn trình duyệt)"
                )
            }
            if (evaluateTreeAllowed && windowRoot != null) {
                val detectedUrl = extractBrowserUrl(windowRoot, pkg)
                if (detectedUrl != null) {
                    val matchedDomain = DomainMatcher.findMatchedBlockedDomain(
                        detectedUrl,
                        prefs.getBlockedDomains()
                    )
                    if (matchedDomain != null) {
                        val appLabel = resolveAppLabel(pkg)
                        return LockDecision(
                            packageName = pkg,
                            title = "$appLabel • Web bị chặn",
                            reason = "Phát hiện truy cập trang bị chặn ($matchedDomain)",
                            logDetail = "$appLabel → $matchedDomain"
                        )
                    }
                }
            }
            return null
        }

        if (prefs.isPackageBlocked(pkg)) {
            val appLabel = resolveAppLabel(pkg)
            return LockDecision(
                packageName = pkg,
                title = appLabel,
                reason = "Ứng dụng này đang được phụ huynh khóa",
                logDetail = "$appLabel ($pkg)"
            )
        }

        if (pkg == GuardPrefs.YOUTUBE_PACKAGE && prefs.blockYouTubeShorts && evaluateTreeAllowed) {
            checkAndBlockYouTubeShorts(windowRoot ?: rootInActiveWindow)
        }

        // Scan Custom Tabs & embedded WebViews inside unblocked third-party apps
        if (evaluateTreeAllowed && windowRoot != null) {
            val matchedWebViewDomain = detectEmbeddedWebBlockedDomain(windowRoot)
            if (matchedWebViewDomain != null) {
                val appLabel = resolveAppLabel(pkg)
                return LockDecision(
                    packageName = pkg,
                    title = "$appLabel • Web bị chặn",
                    reason = "Phát hiện mở trang bị chặn ($matchedWebViewDomain)",
                    logDetail = "$appLabel (WebView) → $matchedWebViewDomain"
                )
            }
        }

        return null
    }

    private fun handleSystemUiTamperIfNeeded(event: AccessibilityEvent) {
        if (!prefs.isProtectionEnabled ||
            !prefs.hasPin() ||
            !prefs.protectSettings ||
            UnlockSessionManager.isTemporarilyUnlocked(GuardPrefs.SETTINGS_PACKAGE)
        ) {
            return
        }

        val now = SystemClock.elapsedRealtime()
        val isStateChanged = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isStateChanged && now - lastSystemUiCheckElapsed < CONTENT_CHECK_THROTTLE_MS) {
            return
        }
        lastSystemUiCheckElapsed = now

        val roots = ArrayList<AccessibilityNodeInfo>(3)
        event.source?.let { roots.add(it) }
        rootInActiveWindow?.let { active ->
            if (active.packageName?.toString() == SYSTEM_UI_PACKAGE) {
                roots.add(active)
            }
        }
        try {
            for (win in windows) {
                val r = win.root
                if (r?.packageName?.toString() == SYSTEM_UI_PACKAGE) {
                    roots.add(r)
                }
            }
        } catch (_: Exception) {
        }

        val detected = roots.any { root ->
            var visited = 0
            containsSystemUiUserSwitcher(root, depth = 0) {
                visited++
                visited <= 100
            }
        }

        if (detected) {
            if (now - lastSystemUiBackElapsed >= 800L) {
                lastSystemUiBackElapsed = now
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
            triggerLock(
                packageName = GuardPrefs.SETTINGS_PACKAGE,
                appLabel = "Bảo vệ tài khoản",
                reason = "Không cho phép chuyển sang tài khoản Khách khi chưa nhập PIN phụ huynh",
                logDetail = "Chặn chuyển tài khoản Khách / Đa người dùng"
            )
        }
    }

    private fun containsSystemUiUserSwitcher(
        node: AccessibilityNodeInfo?,
        depth: Int,
        budgetCheck: () -> Boolean
    ): Boolean {
        if (node == null || depth > 8 || !budgetCheck()) return false

        val viewId = node.viewIdResourceName?.lowercase(Locale.US).orEmpty()
        if (viewId.contains("user_switcher") ||
            viewId.contains("multi_user_avatar") ||
            viewId.contains("guest_user")
        ) {
            // Only trigger when an actual interactive switcher dialog/panel is open, not the tiny collapsed status bar icon
            if (viewId.contains("user_switcher_dialog") ||
                viewId.contains("user_switcher_item") ||
                viewId.contains("guest_user")
            ) {
                return true
            }
        }

        val text = node.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
        val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US).orEmpty()

        if (text in EXACT_GUEST_LABELS || desc in EXACT_GUEST_LABELS) {
            return true
        }
        for (phrase in MULTI_USER_PHRASE_KEYWORDS) {
            if (text.contains(phrase) || desc.contains(phrase)) {
                return true
            }
        }

        for (i in 0 until node.childCount) {
            if (containsSystemUiUserSwitcher(node.getChild(i), depth + 1, budgetCheck)) {
                return true
            }
        }
        return false
    }

    private fun detectEmbeddedWebBlockedDomain(root: AccessibilityNodeInfo): String? {
        val blockedDomains = prefs.getBlockedDomains()
        if (blockedDomains.isEmpty()) return null

        // (a) Check known Custom Tab URL bars directly by View ID
        for (viewId in GENERIC_URL_BAR_IDS) {
            val nodes = root.findAccessibilityNodeInfosByViewId(viewId)
            if (!nodes.isNullOrEmpty()) {
                for (node in nodes) {
                    val raw = node.text?.toString()?.trim()
                    if (!raw.isNullOrEmpty()) {
                        val matched = DomainMatcher.findMatchedBlockedDomain(raw, blockedDomains)
                        if (matched != null) return matched
                    }
                }
            }
        }

        // (b) Bounded traversal (depth <= 8, maxNodes <= 120): ONLY match domains if an actual WebView exists
        var hasWebView = false
        val urlCandidates = ArrayList<String>(6)
        var visitedNodes = 0

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_WEBVIEW_SCAN_DEPTH || visitedNodes >= MAX_WEBVIEW_SCAN_NODES) {
                return
            }
            visitedNodes++

            val cls = node.className?.toString().orEmpty()
            if (WEBVIEW_CLASS_PREFIXES.any { cls.startsWith(it) || cls.contains(it) }) {
                hasWebView = true
            }

            val text = node.text?.toString()?.trim()
            if (!text.isNullOrEmpty() && text.length <= 512 && DomainMatcher.looksLikeUrlOrDomain(text)) {
                urlCandidates.add(text)
            }
            val desc = node.contentDescription?.toString()?.trim()
            if (!desc.isNullOrEmpty() && desc.length <= 512 && DomainMatcher.looksLikeUrlOrDomain(desc)) {
                urlCandidates.add(desc)
            }

            for (i in 0 until node.childCount) {
                if (visitedNodes >= MAX_WEBVIEW_SCAN_NODES) break
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(root, 0)
        if (!hasWebView || urlCandidates.isEmpty()) return null

        for (candidate in urlCandidates) {
            val matched = DomainMatcher.findMatchedBlockedDomain(candidate, blockedDomains)
            if (matched != null) return matched
        }
        return null
    }

    private fun buildQuotaExemptPackages(): Set<String> {
        val result = HashSet<String>(launcherPackages.size + imePackages.size + 12)
        result.addAll(launcherPackages)
        result.addAll(imePackages)
        result.addAll(PACKAGE_INSTALLER_PACKAGES)
        result.addAll(OEM_SECURITY_PACKAGES)
        result.add(packageName)
        result.add(GuardPrefs.SETTINGS_PACKAGE)
        result.add(SYSTEM_UI_PACKAGE)
        result.add("android")
        return result
    }

    private fun isTransientSystemPackage(pkg: String): Boolean {
        return pkg == SYSTEM_UI_PACKAGE ||
            pkg == "android" ||
            pkg == "com.android.keyguard" ||
            pkg == "com.samsung.android.app.aodservice" ||
            pkg.startsWith("com.samsung.android.biometrics") ||
            pkg.startsWith("com.google.android.biometric") ||
            pkg in imePackages
    }

    private fun checkAndBlockYouTubeShorts(root: AccessibilityNodeInfo?) {
        if (root == null) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastShortsBackElapsed < SHORTS_BACK_COOLDOWN_MS) return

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
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.US)
            val text = node.text?.toString()?.trim()?.lowercase(Locale.US)
            if (desc == "shorts" || text == "shorts") {
                return true
            }
        }
        for (i in 0 until node.childCount) {
            if (isSelectedShortsTab(node.getChild(i), depth + 1)) return true
        }
        return false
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
        val viewIds = (BROWSER_URL_BAR_IDS[pkg].orEmpty() + GENERIC_URL_BAR_IDS).distinct()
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
            if (!text.isNullOrEmpty() && DomainMatcher.looksLikeUrlOrDomain(text)) {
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
        val text = node.text?.toString()?.lowercase(Locale.US)
        val desc = node.contentDescription?.toString()?.lowercase(Locale.US)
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

    private fun exitBlockedWindowsToHome() {
        val blockedPkg = overlayManager.currentBlockedPackage
        val rawWindows = try {
            windows
        } catch (_: Exception) {
            emptyList()
        }

        if (blockedPkg != null && rawWindows.any { win ->
                win.isInPictureInPictureMode && win.root?.packageName?.toString() == blockedPkg
            }
        ) {
            if (tryDismissSystemPipControls(rawWindows)) {
                overlayManager.dismiss()
                navigateToLauncherHome()
                return
            }
            // Expand paused PiP window briefly while keeping audio paused, then collapse cleanly to Home
            pipCollapsingUntilElapsed = SystemClock.elapsedRealtime() + 550L
            val launchIntent = packageManager.getLaunchIntentForPackage(blockedPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            if (launchIntent != null) {
                try {
                    startActivity(launchIntent)
                } catch (_: Exception) {
                }
            }
            mainHandler.postDelayed({
                overlayManager.dismiss()
                navigateToLauncherHome()
            }, 220L)
            mainHandler.postDelayed({
                pipCollapsingUntilElapsed = 0L
                inspectVisibleWindows(triggerPkg = null, event = null, forceCheck = true)
            }, 560L)
            return
        }

        overlayManager.dismiss()
        navigateToLauncherHome()
    }

    private fun tryDismissSystemPipControls(rawWindows: List<AccessibilityWindowInfo>): Boolean {
        for (win in rawWindows) {
            val root = win.root ?: continue
            val pkg = root.packageName?.toString() ?: continue
            if (pkg != SYSTEM_UI_PACKAGE && !win.isInPictureInPictureMode) continue
            for (viewId in PIP_CLOSE_VIEW_IDS) {
                val nodes = root.findAccessibilityNodeInfosByViewId(viewId)
                if (!nodes.isNullOrEmpty()) {
                    for (node in nodes) {
                        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            return true
                        }
                    }
                }
            }
        }
        return false
    }

    private fun navigateToLauncherHome() {
        performGlobalAction(GLOBAL_ACTION_HOME)
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        try {
            startActivity(homeIntent)
        } catch (_: Exception) {
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::overlayManager.isInitialized) {
            overlayManager.onConfigurationChanged(newConfig)
        }
    }

    override fun onInterrupt() {
        overlayManager.dismiss()
    }

    override fun onDestroy() {
        isRunning = false
        if (instanceRef === this) {
            instanceRef = null
        }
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

        @Volatile
        private var instanceRef: GuardAccessibilityService? = null

        fun requestImmediateRecheck() {
            val service = instanceRef ?: return
            service.mainHandler.post {
                service.inspectVisibleWindows(triggerPkg = null, event = null, forceCheck = true)
            }
        }

        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        private const val CONTENT_CHECK_THROTTLE_MS = 250L
        private const val SHORTS_BACK_COOLDOWN_MS = 1200L
        private const val PERIODIC_SCHEDULE_CHECK_MS = 15_000L
        private const val MAX_WEBVIEW_SCAN_DEPTH = 8
        private const val MAX_WEBVIEW_SCAN_NODES = 120

        private val PIP_CLOSE_VIEW_IDS = listOf(
            "com.android.systemui:id/close_button",
            "com.android.systemui:id/dismiss"
        )

        private val APP_INFO_DANGER_VIEW_IDS = listOf(
            "com.android.settings:id/action_buttons",
            "com.android.settings:id/button1",
            "com.android.settings:id/button2",
            "com.miui.securitycenter:id/am_detail_force_stop",
            "com.miui.securitycenter:id/am_detail_uninstall"
        )

        private val PACKAGE_INSTALLER_PACKAGES = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller"
        )

        private val OEM_SECURITY_PACKAGES = setOf(
            "com.miui.securitycenter",
            "com.coloros.safecenter",
            "com.oplus.safecenter",
            "com.vivo.permissionmanager",
            "com.iqoo.secure"
        )

        private val KIDGUARD_TAMPER_KEYWORDS = listOf(
            "kidguard",
            "com.kidguard.app"
        )

        private val APP_INFO_DANGER_KEYWORDS = listOf(
            "buộc dừng",
            "force stop",
            "xóa dữ liệu",
            "clear data",
            "xóa bộ nhớ",
            "clear storage",
            "gỡ cài đặt",
            "uninstall"
        )

        private val EXACT_GUEST_LABELS = setOf(
            "khách",
            "guest"
        )

        private val MULTI_USER_PHRASE_KEYWORDS = listOf(
            "thêm người dùng",
            "add user",
            "chuyển đổi người dùng",
            "switch user",
            "nhiều người dùng",
            "multiple users",
            "chế độ khách",
            "tài khoản khách",
            "guest user"
        )

        private val WEBVIEW_CLASS_PREFIXES = listOf(
            "android.webkit.WebView",
            "org.chromium.",
            "com.uc.webkit"
        )

        private val YOUTUBE_SHORTS_VIEW_IDS = listOf(
            "com.google.android.youtube:id/reel_recycler",
            "com.google.android.youtube:id/reel_player_page_container",
            "com.google.android.youtube:id/reel_watch_fragment_root",
            "com.google.android.youtube:id/reel_watch_player",
            "com.google.android.youtube:id/reel_progress_bar"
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
            "com.sec.kidsplat.kidsbrowser" to listOf(
                "com.sec.kidsplat.kidsbrowser:id/url_bar",
                "com.sec.android.app.sbrowser:id/location_bar_edit_text"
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
            "org.mozilla.firefox:id/mozac_browser_customtab_url",
            "org.mozilla.firefox:id/url_bar_title",
            "com.microsoft.emmx:id/url_bar",
            "com.brave.browser:id/url_bar",
            "com.coccoc.trinhduyet:id/url_bar",
            "com.duckduckgo.mobile.android:id/omnibarTextInput"
        )
    }
}
