package com.kidguard.app.overlay

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.kidguard.app.R
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.data.UnlockSessionManager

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

    @Volatile
    var isShowing: Boolean = false
        private set

    @Volatile
    var currentBlockedPackage: String? = null
        private set

    fun show(packageName: String, appLabel: String, reason: String) {
        mainHandler.post {
            // Never draw KidGuard's overlay on top of the Android lock screen (biometric/pattern/PIN)
            if (keyguardManager.isKeyguardLocked || keyguardManager.isDeviceLocked) {
                dismissInternal()
                return@post
            }
            if (isShowing && currentBlockedPackage == packageName) {
                overlayView?.findViewById<TextView>(R.id.tvLockedTitle)?.text = appLabel
                overlayView?.findViewById<TextView>(R.id.tvLockedReason)?.text = reason
                requestMediaPause()
                return@post
            }
            dismissInternal()

            currentBlockedPackage = packageName
            selectedDurationMinutes = prefs.unlockDurationMinutes
            enteredPin.clear()

            val themedContext = ContextThemeWrapper(context, R.style.Theme_KidGuard)
            val view = LayoutInflater.from(themedContext).inflate(R.layout.overlay_lock, null)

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
        enteredPin.clear()
    }

    private fun stopCooldownTicker() {
        cooldownRunnable?.let { mainHandler.removeCallbacks(it) }
        cooldownRunnable = null
    }

    private fun bindOverlayControls(view: View, packageName: String, appLabel: String) {
        val dots = listOf(
            view.findViewById<View>(R.id.dot1),
            view.findViewById<View>(R.id.dot2),
            view.findViewById<View>(R.id.dot3),
            view.findViewById<View>(R.id.dot4)
        )
        val tvError = view.findViewById<TextView>(R.id.tvPinError)

        fun updateDots() {
            dots.forEachIndexed { idx, dot ->
                dot.setBackgroundResource(
                    if (idx < enteredPin.length) R.drawable.bg_pin_dot_filled
                    else R.drawable.bg_pin_dot_empty
                )
            }
        }

        val durButtons = mapOf(
            5 to view.findViewById<TextView>(R.id.btnDur5),
            15 to view.findViewById<TextView>(R.id.btnDur15),
            30 to view.findViewById<TextView>(R.id.btnDur30),
            0 to view.findViewById<TextView>(R.id.btnDurScreen)
        )

        fun updateDurationHighlight() {
            durButtons.forEach { (minutes, btn) ->
                val selected = minutes == selectedDurationMinutes
                btn.setTextColor(
                    if (selected) Color.parseColor("#38BDF8") else Color.parseColor("#CBD5E1")
                )
                btn.alpha = if (selected) 1.0f else 0.65f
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
            val alpha = if (enabled) 1.0f else 0.4f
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
                        tvError.text = "Nhập sai quá nhiều! Thử lại sau ${remSec}s"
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

        val digits = if (prefs.randomizeKeypad) {
            listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9").shuffled()
        } else {
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        }

        fun onDigitPressed(digit: String) {
            if (prefs.getPinCooldownRemainingSeconds() > 0) {
                startCooldownTicker()
                return
            }
            if (enteredPin.length >= PIN_LENGTH) return
            tvError.text = ""
            enteredPin.append(digit)
            updateDots()

            if (enteredPin.length == PIN_LENGTH) {
                val candidate = enteredPin.toString()
                if (prefs.verifyPin(candidate)) {
                    prefs.resetPinFailures()
                    UnlockSessionManager.grantTemporaryUnlock(packageName, selectedDurationMinutes)
                    dismissInternal()
                } else {
                    val remaining = prefs.recordPinFailure(appLabel)
                    if (remaining <= 0) {
                        enteredPin.clear()
                        updateDots()
                        startCooldownTicker()
                    } else {
                        tvError.text = "Sai mã PIN! Còn $remaining lần thử"
                        mainHandler.postDelayed({
                            enteredPin.clear()
                            updateDots()
                        }, 350L)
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

        view.findViewById<View>(R.id.btnGoHome).setOnClickListener {
            onGoHome()
        }
    }

    companion object {
        const val PIN_LENGTH = 4
    }
}
