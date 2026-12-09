package com.kidguard.app.overlay

import android.animation.ObjectAnimator
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.kidguard.app.R
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.data.UnlockSessionManager
import com.kidguard.app.service.GuardAccessibilityService
import com.kidguard.app.ui.BiometricUnlockActivity
import com.kidguard.app.ui.WindowInsetsHelper

class LockOverlayManager(
    private val context: Context,
    private val prefs: GuardPrefs,
    private val onGoHome: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: View? = null
    private var activeAudioFocusRequest: AudioFocusRequest? = null
    private val enteredPin = StringBuilder()
    private var selectedDurationMinutes: Int = 15
    private var cooldownRunnable: Runnable? = null

    private var currentAppLabel: String = ""
    private var currentReason: String = ""
    private var currentOrientation: Int = Configuration.ORIENTATION_UNDEFINED
    private var activeKeypadDigits: List<String>? = null

    @Volatile
    var isShowing: Boolean = false
        private set

    @Volatile
    var currentBlockedPackage: String? = null
        private set

    fun show(packageName: String, appLabel: String, reason: String) {
        mainHandler.post {
            // Never draw KidGuard's overlay on top of the Android lock screen or active BiometricUnlockActivity
            if (keyguardManager.isKeyguardLocked ||
                keyguardManager.isDeviceLocked ||
                BiometricUnlockActivity.isAuthenticating
            ) {
                dismissInternal()
                return@post
            }
            if (isShowing && currentBlockedPackage == packageName) {
                currentAppLabel = appLabel
                currentReason = reason
                overlayView?.findViewById<TextView>(R.id.tvLockedTitle)?.text = appLabel
                overlayView?.findViewById<TextView>(R.id.tvLockedReason)?.text = reason
                overlayView?.let { updateOptionalAuthButtons(it, packageName, appLabel) }
                requestMediaPause()
                return@post
            }
            dismissInternal()

            currentBlockedPackage = packageName
            currentAppLabel = appLabel
            currentReason = reason
            currentOrientation = context.resources.configuration.orientation
            selectedDurationMinutes = prefs.unlockDurationMinutes
            enteredPin.clear()
            activeKeypadDigits = generateDigitsForSession()

            attachOverlayView(configOverride = null, packageName = packageName, appLabel = appLabel, reason = reason)
        }
    }

    fun onConfigurationChanged(newConfig: Configuration) {
        mainHandler.post {
            if (!isShowing) return@post
            val pkg = currentBlockedPackage ?: return@post
            if (newConfig.orientation == currentOrientation && overlayView != null) return@post

            currentOrientation = newConfig.orientation
            stopCooldownTicker()
            val oldView = overlayView
            overlayView = null

            attachOverlayView(
                configOverride = newConfig,
                packageName = pkg,
                appLabel = currentAppLabel,
                reason = currentReason
            )

            oldView?.let { view ->
                try {
                    windowManager.removeView(view)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun generateDigitsForSession(): List<String> {
        return if (prefs.randomizeKeypad) {
            listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9").shuffled()
        } else {
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        }
    }

    private fun attachOverlayView(
        configOverride: Configuration?,
        packageName: String,
        appLabel: String,
        reason: String
    ) {
        val baseContext = if (configOverride != null) {
            context.createConfigurationContext(configOverride)
        } else {
            context
        }
        val themedContext = ContextThemeWrapper(baseContext, R.style.Theme_KidGuard)
        val view = LayoutInflater.from(themedContext).inflate(R.layout.overlay_lock, null)

        view.findViewById<View>(R.id.overlaySafeContainer)?.let { safeContainer ->
            WindowInsetsHelper.applySafeInsets(
                safeContainer,
                applyTop = true,
                applyBottom = true,
                applyHorizontal = true
            )
        }

        view.findViewById<TextView>(R.id.tvLockedTitle).text = appLabel
        view.findViewById<TextView>(R.id.tvLockedReason).text = reason

        bindOverlayControls(view, packageName, appLabel)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            windowManager.addView(view, params)
            overlayView = view
            isShowing = true
            requestMediaPause()
        } catch (_: Exception) {
            isShowing = false
            currentBlockedPackage = null
        }
    }

    private fun requestMediaPause() {
        try {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener { }
                .build()
            audioManager.requestAudioFocus(req)
            activeAudioFocusRequest = req
        } catch (_: Exception) {
        }
    }

    private fun releaseMediaPause() {
        activeAudioFocusRequest?.let { req ->
            try {
                audioManager.abandonAudioFocusRequest(req)
            } catch (_: Exception) {
            }
        }
        activeAudioFocusRequest = null
    }

    fun dismiss() {
        mainHandler.post { dismissInternal() }
    }

    private fun dismissInternal() {
        stopCooldownTicker()
        releaseMediaPause()
        overlayView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
        isShowing = false
        currentBlockedPackage = null
        currentAppLabel = ""
        currentReason = ""
        activeKeypadDigits = null
        enteredPin.clear()
    }

    private fun stopCooldownTicker() {
        cooldownRunnable?.let { mainHandler.removeCallbacks(it) }
        cooldownRunnable = null
    }

    private fun updateOptionalAuthButtons(view: View, packageName: String, appLabel: String) {
        val btnBiometric = view.findViewById<View>(R.id.btnBiometricUnlock)
        val btnForgotPin = view.findViewById<View>(R.id.btnForgotPin)

        val showBiometric = prefs.biometricUnlockEnabled && BiometricUnlockActivity.canUseBiometric(context)
        btnBiometric.visibility = if (showBiometric) View.VISIBLE else View.GONE
        btnBiometric.setOnClickListener {
            launchAuthOverlayActivity(
                packageName = packageName,
                appLabel = appLabel,
                authMode = BiometricUnlockActivity.MODE_BIOMETRIC
            )
        }

        val showRecovery = prefs.hasRecoveryCode()
        btnForgotPin.visibility = if (showRecovery) View.VISIBLE else View.GONE
        btnForgotPin.setOnClickListener {
            launchAuthOverlayActivity(
                packageName = packageName,
                appLabel = appLabel,
                authMode = BiometricUnlockActivity.MODE_RECOVERY
            )
        }
    }

    private fun launchAuthOverlayActivity(packageName: String, appLabel: String, authMode: Int) {
        val chosenDuration = selectedDurationMinutes
        BiometricUnlockActivity.isAuthenticating = true
        // Must remove TYPE_ACCESSIBILITY_OVERLAY before opening BiometricPrompt to prevent tapjacking block
        dismissInternal()

        val intent = Intent(context, BiometricUnlockActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_NO_ANIMATION or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(BiometricUnlockActivity.EXTRA_TARGET_PACKAGE, packageName)
            putExtra(BiometricUnlockActivity.EXTRA_TARGET_LABEL, appLabel)
            putExtra(BiometricUnlockActivity.EXTRA_DURATION_MINUTES, chosenDuration)
            putExtra(BiometricUnlockActivity.EXTRA_AUTH_MODE, authMode)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            BiometricUnlockActivity.isAuthenticating = false
            GuardAccessibilityService.requestImmediateRecheck()
        }
    }

    private fun bindOverlayControls(view: View, packageName: String, appLabel: String) {
        val pinDotsContainer = view.findViewById<View>(R.id.pinDotsContainer)
        val dots = listOf(
            view.findViewById<View>(R.id.dot1),
            view.findViewById<View>(R.id.dot2),
            view.findViewById<View>(R.id.dot3),
            view.findViewById<View>(R.id.dot4)
        )
        val tvError = view.findViewById<TextView>(R.id.tvPinError)

        fun updateDots(popIndex: Int = -1) {
            dots.forEachIndexed { idx, dot ->
                val filled = idx < enteredPin.length
                dot.setBackgroundResource(
                    if (filled) R.drawable.bg_pin_dot_filled
                    else R.drawable.bg_pin_dot_empty
                )
                if (idx == popIndex && filled) {
                    dot.animate().scaleX(1.22f).scaleY(1.22f).setDuration(80).withEndAction {
                        dot.animate().scaleX(1.0f).scaleY(1.0f).setDuration(80).start()
                    }.start()
                }
            }
        }
        // Restore any digits already entered before screen rotation
        updateDots()

        fun shakePinDots() {
            ObjectAnimator.ofFloat(
                pinDotsContainer,
                "translationX",
                0f, -18f, 18f, -12f, 12f, -6f, 6f, 0f
            ).apply {
                duration = 280
                start()
            }
        }

        val durButtons = mapOf(
            5 to view.findViewById<TextView>(R.id.btnDur5),
            15 to view.findViewById<TextView>(R.id.btnDur15),
            30 to view.findViewById<TextView>(R.id.btnDur30),
            0 to view.findViewById<TextView>(R.id.btnDurScreen)
        )

        val selectedTextColor = ContextCompat.getColor(context, R.color.overlay_on_accent_container)
        val unselectedTextColor = ContextCompat.getColor(context, R.color.overlay_text_primary)

        fun updateDurationHighlight() {
            durButtons.forEach { (minutes, btn) ->
                val selected = minutes == selectedDurationMinutes
                btn.setBackgroundResource(
                    if (selected) R.drawable.bg_overlay_chip_selected
                    else R.drawable.bg_overlay_chip_unselected
                )
                btn.setTextColor(if (selected) selectedTextColor else unselectedTextColor)
            }
        }

        durButtons.forEach { (minutes, btn) ->
            btn.setOnClickListener {
                selectedDurationMinutes = minutes
                updateDurationHighlight()
            }
        }
        updateDurationHighlight()

        val keyIds = listOf(
            R.id.key1, R.id.key2, R.id.key3,
            R.id.key4, R.id.key5, R.id.key6,
            R.id.key7, R.id.key8, R.id.key9,
            R.id.key0
        )
        val keyViews = keyIds.map { view.findViewById<TextView>(it) }

        fun setKeypadEnabled(enabled: Boolean) {
            val alpha = if (enabled) 1.0f else 0.38f
            keyViews.forEach {
                it.isEnabled = enabled
                it.alpha = alpha
            }
        }

        fun startCooldownTicker() {
            stopCooldownTicker()
            val runnable = object : Runnable {
                override fun run() {
                    val remSec = prefs.getPinCooldownRemainingSeconds()
                    if (remSec > 0) {
                        setKeypadEnabled(false)
                        tvError.text = "Nhập sai quá nhiều! Thử lại sau ${formatCooldownWait(remSec)}"
                        mainHandler.postDelayed(this, 1000L)
                    } else {
                        setKeypadEnabled(true)
                        tvError.text = ""
                    }
                }
            }
            cooldownRunnable = runnable
            mainHandler.post(runnable)
        }

        val digits = activeKeypadDigits ?: generateDigitsForSession().also { activeKeypadDigits = it }

        fun onDigitPressed(digit: String) {
            if (prefs.getPinCooldownRemainingSeconds() > 0) {
                startCooldownTicker()
                return
            }
            if (enteredPin.length >= PIN_LENGTH) return
            tvError.text = ""
            enteredPin.append(digit)
            updateDots(popIndex = enteredPin.length - 1)

            if (enteredPin.length == PIN_LENGTH) {
                val candidate = enteredPin.toString()
                if (prefs.verifyPin(candidate)) {
                    prefs.resetPinFailures()
                    UnlockSessionManager.grantTemporaryUnlock(packageName, selectedDurationMinutes)
                    dismissInternal()
                } else {
                    shakePinDots()
                    val remaining = prefs.recordPinFailure(appLabel)
                    if (remaining <= 0) {
                        enteredPin.clear()
                        updateDots()
                        startCooldownTicker()
                    } else {
                        tvError.text = "Sai mã PIN • Còn $remaining lần thử"
                        mainHandler.postDelayed({
                            enteredPin.clear()
                            updateDots()
                        }, 320L)
                    }
                }
            }
        }

        keyViews.forEachIndexed { idx, btn ->
            val digit = digits[idx]
            btn.text = digit
            btn.setOnClickListener { onDigitPressed(digit) }
        }

        if (prefs.getPinCooldownRemainingSeconds() > 0) {
            startCooldownTicker()
        }

        view.findViewById<View>(R.id.keyBack).setOnClickListener {
            if (enteredPin.isNotEmpty()) {
                enteredPin.deleteCharAt(enteredPin.length - 1)
                if (prefs.getPinCooldownRemainingSeconds() <= 0) {
                    tvError.text = ""
                }
                updateDots()
            }
        }

        view.findViewById<View>(R.id.keyClear).setOnClickListener {
            enteredPin.clear()
            if (prefs.getPinCooldownRemainingSeconds() <= 0) {
                tvError.text = ""
            }
            updateDots()
        }

        updateOptionalAuthButtons(view, packageName, appLabel)

        view.findViewById<View>(R.id.btnGoHome).setOnClickListener {
            onGoHome()
        }
    }

    companion object {
        const val PIN_LENGTH = 4

        fun formatCooldownWait(seconds: Int): String {
            if (seconds < 60) return "${seconds}s"
            val mins = seconds / 60
            val secs = seconds % 60
            return if (secs == 0) "${mins}p" else "${mins}p ${secs}s"
        }
    }
}
