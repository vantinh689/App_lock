package com.kidguard.app.core.system.overlay

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.MainThread
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.kidguard.app.core.system.accessibility.FailedUnlockAttemptHandler
import com.kidguard.app.core.system.accessibility.LockEngineStateHolder
import com.kidguard.app.core.system.accessibility.UnlockSessionTracker
import com.kidguard.app.core.system.tamper.AntiTamperSessionManager
import com.kidguard.app.di.ApplicationScope
import com.kidguard.app.di.IoDispatcher
import com.kidguard.app.di.MainDispatcher
import com.kidguard.app.domain.model.AuthMethod
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.usecase.VerifyUnlockCredentialUseCase
import com.kidguard.app.ui.lockoverlay.LockOverlayScreen
import com.kidguard.app.ui.lockoverlay.LockOverlayUiState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Renders the zero-delay Jetpack Compose Lock Screen directly over protected apps via WindowManager
 * (`TYPE_APPLICATION_OVERLAY`) with `FLAG_SECURE`, off-thread icon loading, brute-force rate limiting,
 * and deterministic lifecycle teardown.
 */
@Singleton
class OverlayLockManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val windowManager: WindowManager,
    private val packageManager: PackageManager,
    private val stateHolder: LockEngineStateHolder,
    private val unlockSessionTracker: UnlockSessionTracker,
    private val antiTamperSessionManager: AntiTamperSessionManager,
    private val verifyUnlockCredentialUseCase: VerifyUnlockCredentialUseCase,
    private val biometricCoordinator: BiometricUnlockCoordinator,
    private val screenRecordingMonitor: ScreenRecordingMonitor,
    private val failedAttemptHandler: FailedUnlockAttemptHandler,
    @ApplicationScope private val appScope: CoroutineScope,
    @MainDispatcher private val mainDispatcher: CoroutineDispatcher,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {

    private val uiStateFlow = MutableStateFlow<LockOverlayUiState?>(null)
    private val iconCache = LruCache<String, Drawable>(32)

    private var rootContainer: FrameLayout? = null
    private var lifecycleOwner: OverlayComposeLifecycleOwner? = null
    private var iconLoadJob: Job? = null
    private var cooldownJob: Job? = null

    @Volatile
    private var lockoutUntilElapsedMs: Long = 0L

    @Volatile
    var activeOverlayPackage: String? = null
        private set

    val isOverlayVisible: Boolean
        get() = rootContainer != null && activeOverlayPackage != null

    @MainThread
    fun dismissExpiredAppLock() {
        val current = uiStateFlow.value ?: return
        if (current.isAntiTamperIntercept) return
        if (!stateHolder.getSecurityConfigSnapshot().isMasterProtectionEnabled) {
            dismissOverlay()
            return
        }
        val webKey = current.customUnlockSessionKey
        if (webKey != null && stateHolder.isWebRuleActive(webKey.removePrefix("web:"))) return
        val lock = stateHolder.getLockedAppSnapshot(current.targetPackageName)
        if (lock == null) dismissOverlay()
        else if (webKey != null) showLockOverlay(lock)
    }

    init {
        appScope.launch(mainDispatcher) {
            biometricCoordinator.authResults.collectLatest { result ->
                when (result) {
                    is BiometricAuthResult.Authenticated -> {
                        val activePkg = activeOverlayPackage
                        if (activePkg != null && activePkg == result.targetPackageName) {
                            onAuthenticationSucceeded(activePkg)
                        }
                    }

                    BiometricAuthResult.Cancelled,
                    is BiometricAuthResult.Failed -> Unit
                }
            }
        }
        appScope.launch(mainDispatcher) {
            screenRecordingMonitor.isRecordingDetected.collectLatest { isRecording ->
                val current = uiStateFlow.value
                if (current != null && current.isScreenRecordingDetected != isRecording) {
                    uiStateFlow.value = current.copy(isScreenRecordingDetected = isRecording)
                }
            }
        }
    }

    /**
     * Attaches (or updates in-place) the lock overlay immediately on the Main thread
     * with ZERO disk/PackageManager I/O before `windowManager.addView(...)`.
     */
    fun showLockOverlay(lockedApp: LockedApp) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            showLockOverlayOnMain(lockedApp, isAntiTamper = false)
        } else {
            appScope.launch(mainDispatcher) {
                showLockOverlayOnMain(lockedApp, isAntiTamper = false)
            }
        }
    }

    /**
     * Blocks access to a matched web domain or URL path inside a browser / Custom Tab / WebView.
     * Authenticating unlocks `"web:$matchedRule"` for the active browser session.
     */
    fun showWebLinkBlockOverlay(hostPackageName: String, matchedRule: String) {
        val syntheticTarget = LockedApp(
            packageName = hostPackageName,
            appLabel = hostPackageName,
            isLocked = true,
            fakeCrashEnabled = false
        )
        val sessionKey = "web:$matchedRule"
        val reason = "Blocked Web Link • $matchedRule"
        if (Looper.myLooper() == Looper.getMainLooper()) {
            showLockOverlayOnMain(
                lockedApp = syntheticTarget,
                isAntiTamper = false,
                customSessionKey = sessionKey,
                blockedLinkReason = reason
            )
        } else {
            appScope.launch(mainDispatcher) {
                showLockOverlayOnMain(
                    lockedApp = syntheticTarget,
                    isAntiTamper = false,
                    customSessionKey = sessionKey,
                    blockedLinkReason = reason
                )
            }
        }
    }

    /**
     * Triggered immediately after `GLOBAL_ACTION_BACK` when `AntiTamperGuard` catches an
     * unauthorized attempt to Force Stop, Clear Data, deactivate Device Admin, or disable
     * VaultGuard's Accessibility Service. Successful auth unlocks a 30-second admin window.
     */
    fun showAntiTamperOverlay(tamperedSystemPackage: String) {
        val syntheticTarget = LockedApp(
            packageName = tamperedSystemPackage,
            appLabel = "VaultGuard Anti-Tamper",
            isLocked = true,
            fakeCrashEnabled = false
        )
        if (Looper.myLooper() == Looper.getMainLooper()) {
            showLockOverlayOnMain(syntheticTarget, isAntiTamper = true)
        } else {
            appScope.launch(mainDispatcher) {
                showLockOverlayOnMain(syntheticTarget, isAntiTamper = true)
            }
        }
    }

    @MainThread
    private fun showLockOverlayOnMain(
        lockedApp: LockedApp,
        isAntiTamper: Boolean,
        customSessionKey: String? = null,
        blockedLinkReason: String? = null
    ) {
        if (!Settings.canDrawOverlays(context)) return

        if (
            isOverlayVisible &&
            activeOverlayPackage == lockedApp.packageName &&
            uiStateFlow.value?.customUnlockSessionKey == customSessionKey
        ) {
            return
        }

        val config = stateHolder.getSecurityConfigSnapshot()
        val effectiveMethod = if (config.authMethod == AuthMethod.PATTERN) {
            AuthMethod.PATTERN
        } else {
            AuthMethod.PIN
        }
        val canUseBiometric = config.biometricEnabled && biometricCoordinator.isBiometricHardwareReady()
        val cachedIcon = if (isAntiTamper) null else iconCache.get(lockedApp.packageName)
        val fastLabel = if (isAntiTamper) {
            "VaultGuard Anti-Tamper"
        } else {
            lockedApp.appLabel.ifBlank { lockedApp.packageName }
        }
        val activeCooldownSec = currentLockoutRemainingSeconds()

        val newState = LockOverlayUiState(
            targetPackageName = lockedApp.packageName,
            targetAppLabel = fastLabel,
            appIcon = cachedIcon,
            authMethod = effectiveMethod,
            pinLength = config.pinLength,
            shufflePinPad = config.shufflePinPad,
            showBiometricButton = canUseBiometric,
            showFakeCrashCover = if (isAntiTamper || customSessionKey != null) false else lockedApp.fakeCrashEnabled,
            isAntiTamperIntercept = isAntiTamper,
            customUnlockSessionKey = customSessionKey,
            blockedLinkReason = blockedLinkReason,
            isScreenRecordingDetected = screenRecordingMonitor.isRecordingDetected.value,
            failedAttempts = 0,
            lockoutRemainingSeconds = activeCooldownSec,
            errorTriggerToken = 0
        )

        activeOverlayPackage = lockedApp.packageName
        uiStateFlow.value = newState

        // 1. Attach WindowManager view FIRST (< 2ms touch blocking!)
        if (rootContainer == null) {
            attachOverlayWindow()
        }

        // 2. Decode uncached APK icon/label asynchronously off the Main thread
        if (!isAntiTamper && (cachedIcon == null || fastLabel == lockedApp.packageName)) {
            loadAppMetadataAsync(lockedApp.packageName)
        }

        if (activeCooldownSec > 0) {
            startCooldownTicker()
        }

        if (canUseBiometric && !newState.showFakeCrashCover) {
            biometricCoordinator.requestBiometricPrompt(
                targetPackageName = newState.targetPackageName,
                targetAppLabel = newState.targetAppLabel
            )
        }
    }

    private fun loadAppMetadataAsync(packageName: String) {
        iconLoadJob?.cancel()
        iconLoadJob = appScope.launch(ioDispatcher) {
            val resolvedLabel = runCatching {
                val info = packageManager.getApplicationInfo(packageName, 0)
                packageManager.getApplicationLabel(info).toString()
            }.getOrNull()

            val resolvedIcon = iconCache.get(packageName) ?: runCatching {
                packageManager.getApplicationIcon(packageName).also { drawable ->
                    iconCache.put(packageName, drawable)
                }
            }.getOrNull()

            withContext(mainDispatcher) {
                val latest = uiStateFlow.value
                if (latest != null && latest.targetPackageName == packageName) {
                    uiStateFlow.value = latest.copy(
                        targetAppLabel = resolvedLabel?.takeIf { it.isNotBlank() } ?: latest.targetAppLabel,
                        appIcon = resolvedIcon ?: latest.appIcon
                    )
                }
            }
        }
    }

    fun dismissOverlay() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dismissOverlayOnMain()
        } else {
            appScope.launch(mainDispatcher) {
                dismissOverlayOnMain()
            }
        }
    }

    @MainThread
    private fun dismissOverlayOnMain() {
        iconLoadJob?.cancel()
        iconLoadJob = null
        cooldownJob?.cancel()
        cooldownJob = null
        screenRecordingMonitor.stopMonitoring()

        val container = rootContainer
        val owner = lifecycleOwner
        rootContainer = null
        lifecycleOwner = null
        activeOverlayPackage = null
        uiStateFlow.value = null

        if (container != null) {
            runCatching { windowManager.removeViewImmediate(container) }
        }
        owner?.onDestroy()
    }

    @MainThread
    private fun attachOverlayWindow() {
        val owner = OverlayComposeLifecycleOwner().apply {
            onCreate()
            onResume()
        }

        val container = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
                if (
                    event?.keyCode == KeyEvent.KEYCODE_BACK &&
                    event.action == KeyEvent.ACTION_UP
                ) {
                    navigateToHomeLauncher()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        owner.attachToDecorView(container)

        val composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val state by uiStateFlow.collectAsState()
                val current = state
                if (current != null) {
                    LockOverlayScreen(
                        state = current,
                        onSubmitPin = { pinChars -> handlePinSubmission(current, pinChars) },
                        onSubmitPattern = { nodes -> handlePatternSubmission(current, nodes) },
                        onRequestBiometric = {
                            biometricCoordinator.requestBiometricPrompt(
                                targetPackageName = current.targetPackageName,
                                targetAppLabel = current.targetAppLabel
                            )
                        },
                        onRevealFromFakeCrash = {
                            val updated = current.copy(showFakeCrashCover = false)
                            uiStateFlow.value = updated
                            if (updated.showBiometricButton) {
                                biometricCoordinator.requestBiometricPrompt(
                                    targetPackageName = updated.targetPackageName,
                                    targetAppLabel = updated.targetAppLabel
                                )
                            }
                        },
                        onExitToHome = { navigateToHomeLauncher() }
                    )
                }
            }
        }

        container.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        var windowFlags = WindowManager.LayoutParams.FLAG_SECURE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            windowFlags = windowFlags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            windowFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                blurBehindRadius = 56
            }
        }

        runCatching {
            windowManager.addView(container, layoutParams)
            rootContainer = container
            lifecycleOwner = owner
            screenRecordingMonitor.startMonitoring()
        }.onFailure {
            screenRecordingMonitor.stopMonitoring()
            owner.onDestroy()
            activeOverlayPackage = null
            uiStateFlow.value = null
        }
    }

    private fun handlePinSubmission(current: LockOverlayUiState, pinChars: CharArray) {
        if (currentLockoutRemainingSeconds() > 0) {
            Arrays.fill(pinChars, '\u0000')
            return
        }
        appScope.launch(mainDispatcher) {
            val matched = verifyUnlockCredentialUseCase.verifyPin(pinChars)
            if (activeOverlayPackage != current.targetPackageName ||
                uiStateFlow.value?.customUnlockSessionKey != current.customUnlockSessionKey
            ) return@launch
            if (matched) {
                onAuthenticationSucceeded(current.targetPackageName)
            } else {
                recordFailure(current)
            }
        }
    }

    private fun handlePatternSubmission(current: LockOverlayUiState, nodes: List<Int>) {
        if (currentLockoutRemainingSeconds() > 0) return
        appScope.launch(mainDispatcher) {
            val matched = verifyUnlockCredentialUseCase.verifyPattern(nodes)
            if (activeOverlayPackage != current.targetPackageName ||
                uiStateFlow.value?.customUnlockSessionKey != current.customUnlockSessionKey
            ) return@launch
            if (matched) {
                onAuthenticationSucceeded(current.targetPackageName)
            } else {
                recordFailure(current)
            }
        }
    }

    @MainThread
    private fun onAuthenticationSucceeded(packageName: String) {
        val activeState = uiStateFlow.value
        val wasAntiTamper = activeState?.isAntiTamperIntercept == true
        val customKey = activeState?.customUnlockSessionKey
        lockoutUntilElapsedMs = 0L
        if (wasAntiTamper) {
            antiTamperSessionManager.unlockAdminSession(
                AntiTamperSessionManager.DEFAULT_UNLOCK_DURATION_MS
            )
        }
        if (!customKey.isNullOrBlank()) {
            unlockSessionTracker.grantUnlockSession(
                sessionKey = customKey,
                hostPackageName = packageName
            )
        } else {
            unlockSessionTracker.grantUnlockSession(packageName)
        }
        dismissOverlayOnMain()
    }

    @MainThread
    private fun recordFailure(current: LockOverlayUiState) {
        val latest = uiStateFlow.value ?: return
        if (latest.targetPackageName != current.targetPackageName) return

        val nextCount = latest.failedAttempts + 1
        var cooldownSec = 0
        if (nextCount % BRUTE_FORCE_ATTEMPT_WINDOW == 0) {
            lockoutUntilElapsedMs = SystemClock.elapsedRealtime() + BRUTE_FORCE_COOLDOWN_MS
            cooldownSec = (BRUTE_FORCE_COOLDOWN_MS / 1_000L).toInt()
            startCooldownTicker()
        }

        uiStateFlow.value = latest.copy(
            failedAttempts = nextCount,
            lockoutRemainingSeconds = cooldownSec,
            errorTriggerToken = latest.errorTriggerToken + 1
        )

        val config = stateHolder.getSecurityConfigSnapshot()
        failedAttemptHandler.onFailedAttempt(
            targetPackageName = latest.targetPackageName,
            targetAppLabel = latest.targetAppLabel,
            consecutiveFailures = nextCount,
            maxAllowedAttempts = config.intruderMaxAttempts,
            intruderSelfieEnabled = config.intruderSelfieEnabled
        )
    }

    private fun currentLockoutRemainingSeconds(): Int {
        val remainingMs = lockoutUntilElapsedMs - SystemClock.elapsedRealtime()
        return if (remainingMs > 0L) ((remainingMs + 999L) / 1_000L).toInt() else 0
    }

    private fun startCooldownTicker() {
        cooldownJob?.cancel()
        cooldownJob = appScope.launch(mainDispatcher) {
            while (true) {
                val remaining = currentLockoutRemainingSeconds()
                val latest = uiStateFlow.value ?: break
                uiStateFlow.value = latest.copy(lockoutRemainingSeconds = remaining)
                if (remaining <= 0) break
                delay(500L)
            }
        }
    }

    private fun navigateToHomeLauncher() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { context.startActivity(homeIntent) }
        dismissOverlay()
    }

    companion object {
        private const val BRUTE_FORCE_ATTEMPT_WINDOW = 5
        private const val BRUTE_FORCE_COOLDOWN_MS = 30_000L
    }
}
