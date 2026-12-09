package com.kidguard.app.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.kidguard.app.R
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.data.UnlockSessionManager
import com.kidguard.app.overlay.LockOverlayManager
import com.kidguard.app.service.GuardAccessibilityService

class BiometricUnlockActivity : AppCompatActivity() {

    private lateinit var prefs: GuardPrefs
    private lateinit var keyguardManager: KeyguardManager
    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeAudioFocusRequest: AudioFocusRequest? = null
    private var recoveryDialog: AlertDialog? = null
    private var cooldownRunnable: Runnable? = null

    private var etRecoveryField: EditText? = null
    private var etNewPinField: EditText? = null
    private var etConfirmPinField: EditText? = null

    private var targetPackage: String = ""
    private var targetLabel: String = ""
    private var durationMinutes: Int = 15
    private var authMode: Int = MODE_BIOMETRIC

    private var promptLaunched = false
    private var unlockGranted = false
    private var cleanedUp = false

    private lateinit var progressAuth: ProgressBar
    private lateinit var tvCurtainStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowInsetsHelper.configureEdgeToEdge(this, lightSystemBars = false)
        isAuthenticating = true

        prefs = GuardPrefs(this)
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        if (isSystemKeyguardLocked()) {
            cleanupAndFinish(relockIfNeeded = false)
            return
        }

        unlockGranted = savedInstanceState?.getBoolean(STATE_UNLOCK_GRANTED, false) ?: false
        targetPackage = intent.getStringExtra(EXTRA_TARGET_PACKAGE).orEmpty()
        targetLabel = intent.getStringExtra(EXTRA_TARGET_LABEL).orEmpty().ifBlank { "Ứng dụng" }
        durationMinutes = intent.getIntExtra(EXTRA_DURATION_MINUTES, prefs.unlockDurationMinutes)
        authMode = intent.getIntExtra(EXTRA_AUTH_MODE, MODE_BIOMETRIC)

        if (targetPackage.isBlank()) {
            cleanupAndFinish(relockIfNeeded = false)
            return
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    cleanupAndFinish(relockIfNeeded = true)
                }
            }
        )

        setContentView(buildCurtainView())
        requestMediaPause()

        when (authMode) {
            MODE_RECOVERY -> showRecoveryCodeDialog(
                initialRecovery = savedInstanceState?.getString(STATE_DRAFT_RECOVERY).orEmpty(),
                initialNewPin = savedInstanceState?.getString(STATE_DRAFT_NEW_PIN).orEmpty(),
                initialConfirmPin = savedInstanceState?.getString(STATE_DRAFT_CONFIRM_PIN).orEmpty()
            )
            else -> launchBiometricPromptIfReady()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_UNLOCK_GRANTED, unlockGranted)
        etRecoveryField?.text?.toString()?.let { outState.putString(STATE_DRAFT_RECOVERY, it) }
        etNewPinField?.text?.toString()?.let { outState.putString(STATE_DRAFT_NEW_PIN, it) }
        etConfirmPinField?.text?.toString()?.let { outState.putString(STATE_DRAFT_CONFIRM_PIN, it) }
    }

    override fun onResume() {
        super.onResume()
        if (isSystemKeyguardLocked()) {
            cleanupAndFinish(relockIfNeeded = false)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!unlockGranted && !isChangingConfigurations) {
            cleanupAndFinish(relockIfNeeded = true)
        }
    }

    override fun onDestroy() {
        if (isChangingConfigurations) {
            // Rotating screen: release window-bound resources without cancelling active authentication
            stopCooldownTicker()
            recoveryDialog?.let { dlg ->
                if (dlg.isShowing) {
                    try {
                        dlg.dismiss()
                    } catch (_: Exception) {
                    }
                }
            }
            recoveryDialog = null
            releaseMediaPause()
        } else if (!cleanedUp) {
            cleanupAndFinish(relockIfNeeded = !unlockGranted)
        }
        super.onDestroy()
    }

    private fun buildCurtainView(): View {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(ContextCompat.getColor(this@BiometricUnlockActivity, R.color.overlay_bg))
        }

        val root = FrameLayout(this).apply {
            val pad = dp(24)
            setPadding(pad, pad, pad, pad)
        }
        WindowInsetsHelper.applySafeInsets(
            root,
            applyTop = true,
            applyBottom = true,
            applyHorizontal = true
        )

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val iconBadge = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.bg_overlay_icon_badge)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            val ivLock = ImageView(this@BiometricUnlockActivity).apply {
                setImageResource(R.drawable.ic_lock)
                contentDescription = null
                layoutParams = FrameLayout.LayoutParams(dp(26), dp(26)).apply {
                    gravity = Gravity.CENTER
                }
            }
            addView(ivLock)
        }

        val tvTitle = TextView(this).apply {
            text = "Xác thực phụ huynh KidGuard"
            textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(ContextCompat.getColor(this@BiometricUnlockActivity, R.color.overlay_text_primary))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
        }

        val tvTarget = TextView(this).apply {
            text = "Đang mở khóa: $targetLabel (${formatDurationLabel(durationMinutes)})"
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@BiometricUnlockActivity, R.color.overlay_text_secondary))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }

        progressAuth = ProgressBar(this).apply {
            indeterminateTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this@BiometricUnlockActivity, R.color.pin_dot_filled)
            )
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply {
                topMargin = dp(20)
            }
        }

        tvCurtainStatus = TextView(this).apply {
            text = "Chạm cảm biến vân tay để tiếp tục..."
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@BiometricUnlockActivity, R.color.overlay_text_secondary))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }

        val btnCancel = TextView(this).apply {
            text = "Quay lại màn hình khóa"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(ContextCompat.getColor(this@BiometricUnlockActivity, R.color.overlay_on_accent_container))
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_overlay_tonal_cta)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(274), dp(48)).apply {
                topMargin = dp(24)
            }
            setOnClickListener {
                cleanupAndFinish(relockIfNeeded = true)
            }
        }

        content.addView(iconBadge)
        content.addView(tvTitle)
        content.addView(tvTarget)
        content.addView(progressAuth)
        content.addView(tvCurtainStatus)
        content.addView(btnCancel)

        val rootParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER
        }
        root.addView(content, rootParams)
        scroll.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return scroll
    }

    private fun launchBiometricPromptIfReady() {
        if (promptLaunched) return
        if (!prefs.biometricUnlockEnabled || !canUseBiometric(this)) {
            cleanupAndFinish(relockIfNeeded = true)
            return
        }
        promptLaunched = true

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    if (isSystemKeyguardLocked()) {
                        cleanupAndFinish(relockIfNeeded = false)
                        return
                    }
                    unlockGranted = true
                    prefs.resetPinFailures()
                    UnlockSessionManager.grantTemporaryUnlock(targetPackage, durationMinutes)
                    prefs.appendBlockLog(
                        "Mở tạm $targetLabel bằng vân tay (${formatDurationLabel(durationMinutes)})"
                    )
                    cleanupAndFinish(relockIfNeeded = false)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    // Ignore cancellation triggered solely by screen rotation recreation
                    if (isChangingConfigurations) return
                    if (!unlockGranted) {
                        cleanupAndFinish(relockIfNeeded = true)
                    }
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Xác thực phụ huynh KidGuard")
            .setSubtitle("Mở tạm $targetLabel (${formatDurationLabel(durationMinutes)})")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .setNegativeButtonText("Quay lại màn hình khóa")
            .build()

        prompt.authenticate(promptInfo)
    }

    private fun showRecoveryCodeDialog(
        initialRecovery: String = "",
        initialNewPin: String = "",
        initialConfirmPin: String = ""
    ) {
        if (!prefs.hasRecoveryCode()) {
            cleanupAndFinish(relockIfNeeded = true)
            return
        }

        progressAuth.visibility = View.GONE
        tvCurtainStatus.text = "Nhập mã khôi phục dự phòng để mở khóa"

        val dialogScroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(4))
        }
        dialogScroll.addView(container)

        val tilRecovery = TextInputLayout(
            this,
            null,
            com.google.android.material.R.attr.textInputOutlinedStyle
        ).apply {
            hint = "Mã khôi phục (VD: ABCD-EFGH)"
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
        }
        val etRecovery = TextInputEditText(tilRecovery.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            typeface = Typeface.MONOSPACE
            filters = arrayOf(InputFilter.LengthFilter(12))
            if (initialRecovery.isNotEmpty()) setText(initialRecovery)
        }
        etRecoveryField = etRecovery
        tilRecovery.addView(etRecovery)

        val tilNewPin = TextInputLayout(
            this,
            null,
            com.google.android.material.R.attr.textInputOutlinedStyle
        ).apply {
            hint = "Mã PIN 4 số mới (tùy chọn)"
            endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        val etNewPin = TextInputEditText(tilNewPin.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(LockOverlayManager.PIN_LENGTH))
            if (initialNewPin.isNotEmpty()) setText(initialNewPin)
        }
        etNewPinField = etNewPin
        tilNewPin.addView(etNewPin)

        val tilConfirmPin = TextInputLayout(
            this,
            null,
            com.google.android.material.R.attr.textInputOutlinedStyle
        ).apply {
            hint = "Nhập lại mã PIN mới"
            endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }
        val etConfirmPin = TextInputEditText(tilConfirmPin.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(LockOverlayManager.PIN_LENGTH))
            if (initialConfirmPin.isNotEmpty()) setText(initialConfirmPin)
        }
        etConfirmPinField = etConfirmPin
        tilConfirmPin.addView(etConfirmPin)

        val tvError = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@BiometricUnlockActivity, R.color.overlay_error))
            textSize = 13f
            setPadding(0, dp(8), 0, 0)
        }

        container.addView(tilRecovery)
        container.addView(tilNewPin)
        container.addView(tilConfirmPin)
        container.addView(tvError)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Khôi phục quyền phụ huynh")
            .setMessage("Nhập mã khôi phục dự phòng (8 ký tự). Bạn cũng có thể đặt lại mã PIN 4 số mới bên dưới:")
            .setView(dialogScroll)
            .setCancelable(false)
            .setPositiveButton("Xác nhận & Mở khóa", null)
            .setNegativeButton("Quay lại") { _, _ ->
                cleanupAndFinish(relockIfNeeded = true)
            }
            .create()

        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

            fun startCooldownTicker() {
                stopCooldownTicker()
                val runnable = object : Runnable {
                    override fun run() {
                        val remSec = prefs.getPinCooldownRemainingSeconds()
                        if (remSec > 0) {
                            etRecovery.isEnabled = false
                            etNewPin.isEnabled = false
                            etConfirmPin.isEnabled = false
                            positiveBtn.isEnabled = false
                            tvError.text =
                                "Tạm khóa xác thực! Thử lại sau ${LockOverlayManager.formatCooldownWait(remSec)}"
                            mainHandler.postDelayed(this, 1000L)
                        } else {
                            etRecovery.isEnabled = true
                            etNewPin.isEnabled = true
                            etConfirmPin.isEnabled = true
                            positiveBtn.isEnabled = true
                            tvError.text = ""
                        }
                    }
                }
                cooldownRunnable = runnable
                mainHandler.post(runnable)
            }

            if (prefs.getPinCooldownRemainingSeconds() > 0) {
                startCooldownTicker()
            }

            positiveBtn.setOnClickListener {
                if (prefs.getPinCooldownRemainingSeconds() > 0) {
                    startCooldownTicker()
                    return@setOnClickListener
                }

                val candidateCode = etRecovery.text?.toString()?.trim().orEmpty()
                val newPin = etNewPin.text?.toString()?.trim().orEmpty()
                val confirmPin = etConfirmPin.text?.toString()?.trim().orEmpty()

                if (candidateCode.isEmpty()) {
                    tvError.text = "Vui lòng nhập mã khôi phục dự phòng"
                    return@setOnClickListener
                }

                if (newPin.isNotEmpty() || confirmPin.isNotEmpty()) {
                    if (newPin.length != LockOverlayManager.PIN_LENGTH) {
                        tvError.text = "Mã PIN mới phải đúng ${LockOverlayManager.PIN_LENGTH} chữ số"
                        return@setOnClickListener
                    }
                    if (newPin != confirmPin) {
                        tvError.text = "Hai lần nhập mã PIN mới không khớp"
                        return@setOnClickListener
                    }
                }

                if (prefs.verifyRecoveryCode(candidateCode)) {
                    unlockGranted = true
                    prefs.resetPinFailures()
                    if (newPin.isNotEmpty()) {
                        prefs.setPin(newPin)
                        Toast.makeText(
                            this@BiometricUnlockActivity,
                            "Đã đặt lại mã PIN phụ huynh thành công!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    UnlockSessionManager.grantTemporaryUnlock(targetPackage, durationMinutes)
                    prefs.appendBlockLog(
                        "Khôi phục mở khóa $targetLabel (${formatDurationLabel(durationMinutes)})"
                    )
                    dialog.dismiss()
                    cleanupAndFinish(relockIfNeeded = false)
                } else {
                    val remaining = prefs.recordPinFailure("Mã khôi phục ($targetLabel)")
                    if (remaining <= 0) {
                        startCooldownTicker()
                    } else {
                        tvError.text = "Mã khôi phục không đúng • Còn $remaining lần thử"
                    }
                }
            }
        }

        recoveryDialog = dialog
        dialog.show()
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

    private fun stopCooldownTicker() {
        cooldownRunnable?.let { mainHandler.removeCallbacks(it) }
        cooldownRunnable = null
    }

    private fun cleanupAndFinish(relockIfNeeded: Boolean) {
        if (cleanedUp) return
        cleanedUp = true

        stopCooldownTicker()
        recoveryDialog?.let { dlg ->
            if (dlg.isShowing) {
                try {
                    dlg.dismiss()
                } catch (_: Exception) {
                }
            }
        }
        recoveryDialog = null
        releaseMediaPause()
        isAuthenticating = false

        if (relockIfNeeded && !isSystemKeyguardLocked()) {
            GuardAccessibilityService.requestImmediateRecheck()
        }
        if (!isFinishing) {
            finish()
        }
    }

    private fun isSystemKeyguardLocked(): Boolean {
        return keyguardManager.isKeyguardLocked || keyguardManager.isDeviceLocked
    }

    private fun formatDurationLabel(minutes: Int): String {
        return if (minutes <= 0) "đến khi tắt màn" else "$minutes phút"
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        @Volatile
        var isAuthenticating: Boolean = false

        const val EXTRA_TARGET_PACKAGE = "extra_target_package"
        const val EXTRA_TARGET_LABEL = "extra_target_label"
        const val EXTRA_DURATION_MINUTES = "extra_duration_minutes"
        const val EXTRA_AUTH_MODE = "extra_auth_mode"

        const val MODE_BIOMETRIC = 1
        const val MODE_RECOVERY = 2

        private const val STATE_UNLOCK_GRANTED = "state_unlock_granted"
        private const val STATE_DRAFT_RECOVERY = "state_draft_recovery"
        private const val STATE_DRAFT_NEW_PIN = "state_draft_new_pin"
        private const val STATE_DRAFT_CONFIRM_PIN = "state_draft_confirm_pin"

        fun canUseBiometric(context: Context): Boolean {
            return try {
                val manager = BiometricManager.from(context)
                manager.canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK
                ) == BiometricManager.BIOMETRIC_SUCCESS
            } catch (_: Exception) {
                false
            }
        }
    }
}
