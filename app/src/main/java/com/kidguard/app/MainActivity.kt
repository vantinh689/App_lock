package com.kidguard.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.kidguard.app.admin.GuardDeviceAdminReceiver
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.data.ParentAuthSession
import com.kidguard.app.data.TimeAndQuotaPolicy
import com.kidguard.app.data.UnlockSessionManager
import com.kidguard.app.data.UsageStatsHelper
import com.kidguard.app.databinding.ActivityMainBinding
import com.kidguard.app.overlay.LockOverlayManager
import com.kidguard.app.receiver.BootCompletedReceiver
import com.kidguard.app.service.GuardAccessibilityService
import com.kidguard.app.ui.AppPickerActivity
import com.kidguard.app.ui.BiometricUnlockActivity
import com.kidguard.app.ui.WindowInsetsHelper

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: GuardPrefs
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isParentAuthenticated = false
    private var navigatingInternally = false
    private var hasRequestedNotificationPermThisSession = false
    private var suppressQuotaChipCallback = false
    private var suppressUnlockDurationChipCallback = false
    private var biometricAutoPromptedThisGate = false

    private var activePinDialog: AlertDialog? = null
    private var activeAuxDialog: AlertDialog? = null
    private var oneTimeRecoveryDialog: AlertDialog? = null
    private var dialogCooldownRunnable: Runnable? = null

    private var pendingOneTimeRecoveryCode: String? = null
    private var activeModalType: Int = MODAL_NONE
    private var draftPrimaryField: EditText? = null
    private var draftSecondaryField: EditText? = null
    private var draftTertiaryField: EditText? = null
    private var savedDraftPrimary: String = ""
    private var savedDraftSecondary: String = ""
    private var savedDraftTertiary: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowInsetsHelper.configureEdgeToEdge(this, lightSystemBars = true)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applySafeInsets(
            binding.root,
            applyTop = true,
            applyBottom = false,
            applyHorizontal = true
        )
        WindowInsetsHelper.applySafeInsets(
            binding.scrollDashboard,
            applyTop = false,
            applyBottom = true,
            applyHorizontal = false
        )

        prefs = GuardPrefs(this)
        if (savedInstanceState != null) {
            isParentAuthenticated =
                savedInstanceState.getBoolean(STATE_PARENT_AUTHENTICATED, false) &&
                    ParentAuthSession.isAuthenticated
            navigatingInternally = savedInstanceState.getBoolean(STATE_NAVIGATING_INTERNALLY, false)
            biometricAutoPromptedThisGate =
                savedInstanceState.getBoolean(STATE_BIOMETRIC_PROMPTED, false)
            pendingOneTimeRecoveryCode = savedInstanceState.getString(STATE_PENDING_RECOVERY_CODE)
            activeModalType = savedInstanceState.getInt(STATE_ACTIVE_MODAL, MODAL_NONE)
            savedDraftPrimary = savedInstanceState.getString(STATE_DRAFT_1).orEmpty()
            savedDraftSecondary = savedInstanceState.getString(STATE_DRAFT_2).orEmpty()
            savedDraftTertiary = savedInstanceState.getString(STATE_DRAFT_3).orEmpty()
        }

        binding.root.visibility = if (isParentAuthenticated) View.VISIBLE else View.INVISIBLE
        setupUi()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_PARENT_AUTHENTICATED, isParentAuthenticated)
        outState.putBoolean(STATE_NAVIGATING_INTERNALLY, navigatingInternally)
        outState.putBoolean(STATE_BIOMETRIC_PROMPTED, biometricAutoPromptedThisGate)
        outState.putString(STATE_PENDING_RECOVERY_CODE, pendingOneTimeRecoveryCode)
        outState.putInt(STATE_ACTIVE_MODAL, activeModalType)
        outState.putString(STATE_DRAFT_1, draftPrimaryField?.text?.toString().orEmpty())
        outState.putString(STATE_DRAFT_2, draftSecondaryField?.text?.toString().orEmpty())
        outState.putString(STATE_DRAFT_3, draftTertiaryField?.text?.toString().orEmpty())
    }

    override fun onResume() {
        super.onResume()
        navigatingInternally = false
        if (!ParentAuthSession.isAuthenticated) {
            isParentAuthenticated = false
        }
        refreshStatus()
        refreshBlockedAppsPreview()
        refreshStudyAndBedtimeUi()
        refreshSecurityUi()
        refreshUsageStats()
        refreshLogs()

        if (!isParentAuthenticated) {
            binding.root.visibility = View.INVISIBLE
            if (activePinDialog?.isShowing != true) {
                if (!prefs.hasPin()) {
                    showSetupPinDialog(
                        isChange = false,
                        initialPin1 = savedDraftPrimary,
                        initialPin2 = savedDraftSecondary
                    )
                } else if (activeModalType == MODAL_RECOVERY_RESET) {
                    showRecoveryResetDialog(
                        initialRecovery = savedDraftPrimary,
                        initialNewPin = savedDraftSecondary,
                        initialConfirmPin = savedDraftTertiary
                    )
                } else {
                    showVerifyPinDialog(initialPin = savedDraftPrimary)
                }
                clearRestoredDrafts()
            }
        } else {
            binding.root.visibility = View.VISIBLE
            requestNotificationPermissionIfNeeded()

            val recoveryToRestore = pendingOneTimeRecoveryCode
            if (!recoveryToRestore.isNullOrEmpty() && oneTimeRecoveryDialog?.isShowing != true) {
                showOneTimeRecoveryCodeDialog(recoveryToRestore)
            } else if (activeAuxDialog?.isShowing != true) {
                when (activeModalType) {
                    MODAL_CHANGE_PIN -> showSetupPinDialog(
                        isChange = true,
                        initialPin1 = savedDraftPrimary,
                        initialPin2 = savedDraftSecondary
                    )
                    MODAL_MANAGE_DOMAINS -> showManageDomainsDialog(
                        initialText = savedDraftPrimary.takeIf { it.isNotEmpty() }
                    )
                }
                clearRestoredDrafts()
            }
        }
    }

    private fun clearRestoredDrafts() {
        savedDraftPrimary = ""
        savedDraftSecondary = ""
        savedDraftTertiary = ""
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isInMultiWindowMode && !isTopResumedActivity && !navigatingInternally && isParentAuthenticated) {
            lockParentSession()
        }
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) {
            stopDialogCooldownTicker()
            return
        }
        if (!navigatingInternally) {
            lockParentSession()
        }
    }

    override fun onDestroy() {
        stopDialogCooldownTicker()
        dismissAllManagedDialogs()
        super.onDestroy()
    }

    private fun lockParentSession() {
        ParentAuthSession.revoke()
        isParentAuthenticated = false
        biometricAutoPromptedThisGate = false
        activeModalType = MODAL_NONE
        binding.root.visibility = View.INVISIBLE
        stopDialogCooldownTicker()
        dismissAllManagedDialogs()
    }

    private fun dismissAllManagedDialogs() {
        listOf(activePinDialog, activeAuxDialog, oneTimeRecoveryDialog).forEach { dlg ->
            if (dlg?.isShowing == true) {
                try {
                    dlg.dismiss()
                } catch (_: Exception) {
                }
            }
        }
        activePinDialog = null
        activeAuxDialog = null
        oneTimeRecoveryDialog = null
        draftPrimaryField = null
        draftSecondaryField = null
        draftTertiaryField = null
    }

    private fun stopDialogCooldownTicker() {
        dialogCooldownRunnable?.let { mainHandler.removeCallbacks(it) }
        dialogCooldownRunnable = null
    }

    private fun setupUi() {
        binding.switchMasterProtection.isChecked = prefs.isProtectionEnabled
        binding.switchMasterProtection.setOnCheckedChangeListener { _, isChecked ->
            prefs.isProtectionEnabled = isChecked
            refreshStatus()
            if (isChecked) {
                requestNotificationPermissionIfNeeded()
            }
        }

        binding.switchProtectSettings.isChecked = prefs.protectSettings
        binding.switchProtectSettings.setOnCheckedChangeListener { _, isChecked ->
            prefs.protectSettings = isChecked
        }

        binding.switchBlockShorts.isChecked = prefs.blockYouTubeShorts
        binding.switchBlockShorts.setOnCheckedChangeListener { _, isChecked ->
            prefs.blockYouTubeShorts = isChecked
        }

        binding.switchRandomKeypad.isChecked = prefs.randomizeKeypad
        binding.switchRandomKeypad.setOnCheckedChangeListener { _, isChecked ->
            prefs.randomizeKeypad = isChecked
        }

        binding.switchBedtime.isChecked = prefs.bedtimeEnabled
        binding.switchBedtime.setOnCheckedChangeListener { _, isChecked ->
            prefs.bedtimeEnabled = isChecked
            refreshStudyAndBedtimeUi()
            refreshStatus()
        }

        when (prefs.browserMode) {
            GuardPrefs.BROWSER_MODE_BLOCK_DOMAINS -> binding.rbBlockYouTubeOnly.isChecked = true
            else -> binding.rbBlockAllBrowser.isChecked = true
        }
        binding.rgBrowserMode.setOnCheckedChangeListener { _, checkedId ->
            prefs.browserMode = when (checkedId) {
                R.id.rbBlockYouTubeOnly -> GuardPrefs.BROWSER_MODE_BLOCK_DOMAINS
                else -> GuardPrefs.BROWSER_MODE_BLOCK_ALL
            }
        }

        syncUnlockDurationChipSelection(prefs.unlockDurationMinutes)
        binding.chipGroupUnlockDuration.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressUnlockDurationChipCallback) return@setOnCheckedStateChangeListener
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            prefs.unlockDurationMinutes = when (checkedId) {
                R.id.chipDur5 -> 5
                R.id.chipDur15 -> 15
                R.id.chipDur30 -> 30
                else -> 0
            }
        }

        syncDailyQuotaChipSelection(prefs.dailyQuotaMinutes)
        binding.chipGroupDailyQuota.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressQuotaChipCallback) return@setOnCheckedStateChangeListener
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val quota = when (checkedId) {
                R.id.chipQuota30 -> 30
                R.id.chipQuota60 -> 60
                R.id.chipQuota90 -> 90
                R.id.chipQuota120 -> 120
                else -> 0
            }
            prefs.dailyQuotaMinutes = quota
            refreshUsageStats()
            GuardAccessibilityService.requestImmediateRecheck()
            val msg = if (quota <= 0) {
                "Đã tắt hạn mức giải trí hàng ngày"
            } else {
                "Đã đặt hạn mức giải trí $quota phút/ngày"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        binding.btnRegenerateRecoveryCode.setOnClickListener {
            if (prefs.hasRecoveryCode()) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Cấp lại mã khôi phục PIN?")
                    .setMessage("Mã khôi phục cũ sẽ bị hủy hiệu lực ngay lập tức và thay bằng mã dự phòng mới.")
                    .setPositiveButton("Cấp mã mới") { _, _ ->
                        val rawCode = prefs.generateAndSaveRecoveryCode()
                        refreshSecurityUi()
                        showOneTimeRecoveryCodeDialog(rawCode)
                    }
                    .setNegativeButton("Hủy", null)
                    .show()
            } else {
                val rawCode = prefs.generateAndSaveRecoveryCode()
                refreshSecurityUi()
                showOneTimeRecoveryCodeDialog(rawCode)
            }
        }

        // App Picker (Blocked apps)
        binding.btnSelectAppsToLock.setOnClickListener {
            navigatingInternally = true
            startActivity(Intent(this, AppPickerActivity::class.java))
        }

        // Study Mode Controls
        binding.btnStudy30.setOnClickListener { startStudySession(30) }
        binding.btnStudy45.setOnClickListener { startStudySession(45) }
        binding.btnStudy60.setOnClickListener { startStudySession(60) }
        binding.btnSelectStudyApps.setOnClickListener {
            navigatingInternally = true
            val intent = Intent(this, AppPickerActivity::class.java).apply {
                putExtra(AppPickerActivity.EXTRA_STUDY_PICKER, true)
            }
            startActivity(intent)
        }
        binding.btnStopStudyMode.setOnClickListener {
            prefs.stopStudyMode()
            Toast.makeText(this, "Đã kết thúc Chế độ Giờ học", Toast.LENGTH_SHORT).show()
            refreshStudyAndBedtimeUi()
            refreshStatus()
        }

        // Bedtime Time Pickers
        binding.btnBedtimeStart.setOnClickListener {
            TimePickerDialog(
                this,
                { _, hour, minute ->
                    prefs.bedtimeStartHour = hour
                    prefs.bedtimeStartMinute = minute
                    refreshStudyAndBedtimeUi()
                    refreshStatus()
                },
                prefs.bedtimeStartHour,
                prefs.bedtimeStartMinute,
                true
            ).show()
        }
        binding.btnBedtimeEnd.setOnClickListener {
            TimePickerDialog(
                this,
                { _, hour, minute ->
                    prefs.bedtimeEndHour = hour
                    prefs.bedtimeEndMinute = minute
                    refreshStudyAndBedtimeUi()
                    refreshStatus()
                },
                prefs.bedtimeEndHour,
                prefs.bedtimeEndMinute,
                true
            ).show()
        }

        // Custom Blocked Domains Manager
        binding.btnManageDomains.setOnClickListener {
            showManageDomainsDialog()
        }

        // Permissions
        binding.btnEnableAccessibility.setOnClickListener {
            UnlockSessionManager.grantTemporaryUnlock(GuardPrefs.SETTINGS_PACKAGE, 2)
            navigatingInternally = true
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnEnableUsageStats.setOnClickListener {
            UnlockSessionManager.grantTemporaryUnlock(GuardPrefs.SETTINGS_PACKAGE, 2)
            navigatingInternally = true
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        binding.btnIgnoreBatteryOpt.setOnClickListener {
            requestBatteryOptimizationExemption()
        }

        binding.btnToggleDeviceAdmin.setOnClickListener {
            val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val adminComponent = GuardDeviceAdminReceiver.componentName(this)
            if (dpm.isAdminActive(adminComponent)) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Tắt chế độ chống gỡ cài đặt?")
                    .setMessage("Sau khi tắt quyền Quản trị thiết bị, ứng dụng KidGuard có thể bị gỡ cài đặt khỏi máy.")
                    .setPositiveButton("Tắt quyền") { _, _ ->
                        dpm.removeActiveAdmin(adminComponent)
                        Toast.makeText(this, "Đã tắt chống gỡ cài đặt", Toast.LENGTH_SHORT).show()
                        refreshStatus()
                    }
                    .setNegativeButton("Giữ nguyên", null)
                    .show()
            } else {
                UnlockSessionManager.grantTemporaryUnlock(GuardPrefs.SETTINGS_PACKAGE, 2)
                navigatingInternally = true
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                    putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                    putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Kích hoạt để khóa nút Gỡ cài đặt KidGuard, ngăn trẻ tự ý xóa ứng dụng."
                    )
                }
                startActivity(intent)
            }
        }

        binding.btnLockAllNow.setOnClickListener {
            UnlockSessionManager.lockAllNow()
            Toast.makeText(this, "Đã thu hồi toàn bộ phiên mở tạm thời!", Toast.LENGTH_SHORT).show()
            refreshStatus()
        }

        binding.btnChangePin.setOnClickListener {
            showSetupPinDialog(isChange = true)
        }

        binding.btnClearLogs.setOnClickListener {
            prefs.clearBlockLogs()
            refreshLogs()
        }

        refreshSecurityUi()
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationExemption() {
        UnlockSessionManager.grantTemporaryUnlock(GuardPrefs.SETTINGS_PACKAGE, 2)
        navigatingInternally = true
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(
                    this,
                    "Không mở được màn hình cài đặt tối ưu pin trên thiết bị này",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (hasRequestedNotificationPermThisSession || !prefs.isProtectionEnabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                hasRequestedNotificationPermThisSession = true
                navigatingInternally = true
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQ_POST_NOTIFICATIONS
                )
            }
        }
    }

    private fun syncUnlockDurationChipSelection(durationMinutes: Int) {
        suppressUnlockDurationChipCallback = true
        val targetId = when (durationMinutes) {
            5 -> R.id.chipDur5
            15 -> R.id.chipDur15
            30 -> R.id.chipDur30
            else -> R.id.chipDurScreen
        }
        binding.chipGroupUnlockDuration.check(targetId)
        suppressUnlockDurationChipCallback = false
    }

    private fun syncDailyQuotaChipSelection(quotaMinutes: Int) {
        suppressQuotaChipCallback = true
        val targetId = when (quotaMinutes) {
            30 -> R.id.chipQuota30
            60 -> R.id.chipQuota60
            90 -> R.id.chipQuota90
            120 -> R.id.chipQuota120
            else -> R.id.chipQuotaOff
        }
        binding.chipGroupDailyQuota.check(targetId)
        suppressQuotaChipCallback = false
    }

    private fun refreshSecurityUi() {
        syncUnlockDurationChipSelection(prefs.unlockDurationMinutes)

        val canBiometric = BiometricUnlockActivity.canUseBiometric(this)
        binding.switchBiometricUnlock.setOnCheckedChangeListener(null)
        if (!canBiometric) {
            binding.switchBiometricUnlock.isChecked = false
            binding.switchBiometricUnlock.isEnabled = false
            binding.tvBiometricSubtitle.text =
                "Thiết bị chưa đăng ký vân tay/sinh trắc học trong Cài đặt hệ thống"
        } else {
            binding.switchBiometricUnlock.isEnabled = true
            binding.switchBiometricUnlock.isChecked = prefs.biometricUnlockEnabled
            binding.tvBiometricSubtitle.text =
                "Cho phép phụ huynh chạm vân tay thay cho mã PIN 4 số"
        }
        binding.switchBiometricUnlock.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked && !BiometricUnlockActivity.canUseBiometric(this)) {
                binding.switchBiometricUnlock.isChecked = false
                Toast.makeText(
                    this,
                    "Vui lòng đăng ký vân tay trong Cài đặt máy trước",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnCheckedChangeListener
            }
            prefs.biometricUnlockEnabled = isChecked
            Toast.makeText(
                this,
                if (isChecked) "Đã bật mở khóa bằng vân tay" else "Đã tắt mở khóa bằng vân tay",
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.btnRegenerateRecoveryCode.text = if (prefs.hasRecoveryCode()) {
            "Cấp lại mã khôi phục PIN dự phòng"
        } else {
            "Tạo mã khôi phục PIN dự phòng"
        }
    }

    private fun startStudySession(minutes: Int) {
        prefs.startStudyMode(minutes)
        Toast.makeText(this, "Đã bật Chế độ Giờ học trong $minutes phút", Toast.LENGTH_SHORT).show()
        refreshStudyAndBedtimeUi()
        refreshStatus()
        refreshLogs()
    }

    private fun refreshStudyAndBedtimeUi() {
        val studyActive = prefs.isStudyModeActive()
        val studyCount = prefs.getStudyAllowedPackages().size
        if (studyActive) {
            val rem = prefs.studyModeRemainingMinutes()
            binding.tvStudyModeStatus.text =
                "Đang hoạt động (còn ~$rem phút) • Cho phép $studyCount ứng dụng học tập"
            binding.tvStudyModeStatus.setTextColor(ContextCompat.getColor(this, R.color.success))
            binding.btnStopStudyMode.visibility = View.VISIBLE
        } else {
            binding.tvStudyModeStatus.text =
                "Đang tắt • Cho phép sẵn $studyCount ứng dụng học tập (Duolingo, VioEdu...)"
            binding.tvStudyModeStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            binding.btnStopStudyMode.visibility = View.GONE
        }

        binding.btnBedtimeStart.text =
            "Bắt đầu • %02d:%02d".format(prefs.bedtimeStartHour, prefs.bedtimeStartMinute)
        binding.btnBedtimeEnd.text =
            "Kết thúc • %02d:%02d".format(prefs.bedtimeEndHour, prefs.bedtimeEndMinute)

        binding.tvBedtimeSummary.text = when {
            prefs.isWithinBedtimeNow() -> "Đang trong khung giờ nghỉ ngơi (${prefs.formatBedtimeRange()})"
            prefs.bedtimeEnabled -> "Tự động khóa mỗi ngày: ${prefs.formatBedtimeRange()}"
            else -> "Tự khóa YouTube & trình duyệt ban đêm"
        }

        val domainCount = prefs.getBlockedDomains().size
        binding.btnManageDomains.text = "Danh sách tên miền bị chặn ($domainCount tên miền)"
    }

    private fun showManageDomainsDialog(initialText: String? = null) {
        val domains = prefs.getBlockedDomains().sorted()
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(4))
        }
        scroll.addView(container)

        val tilDomains = TextInputLayout(
            this,
            null,
            com.google.android.material.R.attr.textInputOutlinedStyle
        ).apply {
            hint = "Mỗi dòng 1 tên miền (VD: youtube.com)"
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
        }
        val etDomains = TextInputEditText(tilDomains.context).apply {
            setText(initialText ?: domains.joinToString("\n"))
            minLines = 5
            maxLines = 9
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        tilDomains.addView(etDomains)
        container.addView(tilDomains)

        activeModalType = MODAL_MANAGE_DOMAINS
        draftPrimaryField = etDomains
        draftSecondaryField = null
        draftTertiaryField = null

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Tên miền web bị chặn")
            .setMessage("Áp dụng cho trình duyệt, Custom Tab và WebView nhúng trong ứng dụng mạng xã hội:")
            .setView(scroll)
            .setPositiveButton("Lưu danh sách") { _, _ ->
                activeModalType = MODAL_NONE
                val newSet = etDomains.text?.toString().orEmpty()
                    .split("\n", ",")
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() }
                    .toSet()
                prefs.setBlockedDomains(newSet)
                refreshStudyAndBedtimeUi()
                Toast.makeText(this, "Đã lưu ${prefs.getBlockedDomains().size} tên miền bị chặn", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy") { _, _ ->
                activeModalType = MODAL_NONE
            }
            .setOnCancelListener {
                activeModalType = MODAL_NONE
            }
            .create()

        dialog.setOnDismissListener {
            if (activeAuxDialog === dialog) {
                activeAuxDialog = null
            }
        }
        activeAuxDialog = dialog
        dialog.show()
    }

    private fun refreshUsageStats() {
        val quota = prefs.dailyQuotaMinutes
        syncDailyQuotaChipSelection(quota)

        val hasPerm = UsageStatsHelper.hasUsageStatsPermission(this)
        if (!hasPerm) {
            binding.btnEnableUsageStats.visibility = View.VISIBLE
            binding.tvUsageHeader.text = "Thời gian sử dụng hôm nay"
            binding.tvUsageTotalBig.text = "--"
            binding.progressDailyQuota.visibility = View.GONE
            binding.tvUsageStats.text =
                "Chưa cấp quyền Truy cập dữ liệu sử dụng. Bấm nút bên dưới để xem thời lượng dùng từng ứng dụng trong ngày."

            if (quota <= 0) {
                binding.tvDailyQuotaSummary.text =
                    "Đang tắt giới hạn • Chọn mốc 30–120 phút để tự khóa giải trí khi hết giờ"
                binding.tvDailyQuotaSummary.setTextColor(
                    ContextCompat.getColor(this, R.color.text_secondary)
                )
            } else {
                binding.tvDailyQuotaSummary.text =
                    "Cần cấp quyền Xem thống kê sử dụng ở trên để KidGuard đếm hạn mức $quota phút/ngày"
                binding.tvDailyQuotaSummary.setTextColor(
                    ContextCompat.getColor(this, R.color.danger)
                )
            }
            return
        }

        binding.btnEnableUsageStats.visibility = View.GONE
        val (totalMinutes, rows) = UsageStatsHelper.getTodayTopUsage(this, limit = 8)
        binding.tvUsageHeader.text = "Thời gian sử dụng hôm nay"
        binding.tvUsageTotalBig.text = UsageStatsHelper.formatMinutes(totalMinutes)
        binding.tvUsageStats.text = if (rows.isEmpty()) {
            "Chưa ghi nhận thời gian sử dụng đáng kể nào hôm nay."
        } else {
            rows.joinToString("\n") { row ->
                "${row.label}  •  ${UsageStatsHelper.formatMinutes(row.minutes)}"
            }
        }

        if (quota <= 0) {
            binding.progressDailyQuota.visibility = View.GONE
            binding.tvDailyQuotaSummary.text =
                "Đang tắt giới hạn • Miễn trừ các ứng dụng học tập"
            binding.tvDailyQuotaSummary.setTextColor(
                ContextCompat.getColor(this, R.color.text_secondary)
            )
        } else {
            val usageMap = UsageStatsHelper.getCachedTodayUsageMs(this, forceRefresh = false)
            val usedMonitored = TimeAndQuotaPolicy.computeMonitoredUsageMinutes(
                usageMsByPkg = usageMap,
                exemptPackages = getDashboardExemptPackages(),
                studyAllowedPackages = prefs.getStudyAllowedPackages()
            )
            val pct = ((usedMonitored * 100L) / quota.toLong()).toInt().coerceIn(0, 100)
            binding.progressDailyQuota.visibility = View.VISIBLE
            binding.progressDailyQuota.setProgressCompat(pct, true)

            when {
                usedMonitored >= quota -> {
                    val color = ContextCompat.getColor(this, R.color.danger)
                    binding.progressDailyQuota.setIndicatorColor(color)
                    binding.tvDailyQuotaSummary.text =
                        "Đã chạm hạn mức $quota phút hôm nay (đã dùng $usedMonitored phút giải trí)"
                    binding.tvDailyQuotaSummary.setTextColor(color)
                }
                usedMonitored * 100L >= quota * 80L -> {
                    val color = ContextCompat.getColor(this, R.color.warning)
                    binding.progressDailyQuota.setIndicatorColor(color)
                    binding.tvDailyQuotaSummary.text =
                        "Sắp hết giờ: $usedMonitored / $quota phút giải trí hôm nay (miễn trừ app học tập)"
                    binding.tvDailyQuotaSummary.setTextColor(color)
                }
                else -> {
                    val color = ContextCompat.getColor(this, R.color.primary)
                    binding.progressDailyQuota.setIndicatorColor(color)
                    binding.tvDailyQuotaSummary.text =
                        "Đã dùng $usedMonitored / $quota phút giải trí hôm nay (miễn trừ app học tập)"
                    binding.tvDailyQuotaSummary.setTextColor(
                        ContextCompat.getColor(this, R.color.success)
                    )
                }
            }
        }
    }

    private fun getDashboardExemptPackages(): Set<String> {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launchers = packageManager.queryIntentActivities(homeIntent, PackageManager.MATCH_ALL)
            .mapNotNull { it.activityInfo?.packageName }
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val imes = imm?.enabledInputMethodList?.map { it.packageName }.orEmpty()
        return (launchers + imes + listOf(
            packageName,
            GuardPrefs.SETTINGS_PACKAGE,
            "com.android.systemui",
            "android",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller"
        )).toSet()
    }

    private fun refreshBlockedAppsPreview() {
        val blocked = prefs.getBlockedPackages()
        binding.tvBlockedAppsTitle.text = "Ứng dụng đang khóa (${blocked.size})"

        if (blocked.isEmpty()) {
            binding.tvBlockedAppsPreview.text = "Chưa chọn ứng dụng nào. Chạm nút bên dưới để thiết lập danh sách khóa."
            return
        }

        val pm = packageManager
        val labels = blocked.map { pkg ->
            try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                pkg
            }
        }.sortedBy { it.lowercase() }

        binding.tvBlockedAppsPreview.text = labels.joinToString("  •  ")
    }

    private fun refreshStatus() {
        val serviceActive = GuardAccessibilityService.isRunning ||
            BootCompletedReceiver.isAccessibilityServiceEnabledInSettings(this)
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val deviceAdminActive = dpm.isAdminActive(GuardDeviceAdminReceiver.componentName(this))
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ignoringBatteryOpt = pm.isIgnoringBatteryOptimizations(packageName)
        val activeUnlocks = UnlockSessionManager.activeUnlockCount()

        if (GuardAccessibilityService.isRunning) {
            binding.tvAccessibilityStatus.text = "Dịch vụ Trợ năng: Đang hoạt động"
            binding.tvAccessibilityStatus.setTextColor(ContextCompat.getColor(this, R.color.success))
            binding.btnEnableAccessibility.text = "Đã bật"
        } else {
            binding.tvAccessibilityStatus.text = "Dịch vụ Trợ năng: Cần kích hoạt"
            binding.tvAccessibilityStatus.setTextColor(ContextCompat.getColor(this, R.color.danger))
            binding.btnEnableAccessibility.text = "Bật ngay"
        }

        if (deviceAdminActive) {
            binding.tvDeviceAdminStatus.text = "Chống gỡ cài đặt: Đang bảo vệ"
            binding.tvDeviceAdminStatus.setTextColor(ContextCompat.getColor(this, R.color.success))
            binding.btnToggleDeviceAdmin.text = "Tắt"
        } else {
            binding.tvDeviceAdminStatus.text = "Chống gỡ cài đặt: Chưa bật"
            binding.tvDeviceAdminStatus.setTextColor(ContextCompat.getColor(this, R.color.danger))
            binding.btnToggleDeviceAdmin.text = "Kích hoạt"
        }

        if (ignoringBatteryOpt) {
            binding.tvBatteryOptStatus.text = "Chạy nền ổn định: Đã miễn tối ưu pin"
            binding.tvBatteryOptStatus.setTextColor(ContextCompat.getColor(this, R.color.success))
            binding.btnIgnoreBatteryOpt.visibility = View.GONE
        } else {
            binding.tvBatteryOptStatus.text = "Chạy nền ổn định: Chưa miễn pin"
            binding.tvBatteryOptStatus.setTextColor(ContextCompat.getColor(this, R.color.warning))
            binding.btnIgnoreBatteryOpt.visibility = View.VISIBLE
        }

        // Dynamic Google Play Protect / Family Link Hero Card Styling
        when {
            !prefs.isProtectionEnabled -> {
                binding.cardHeroStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.warning_bg))
                binding.tvHeroTitle.text = "Đang tạm dừng bảo vệ"
                binding.tvHeroTitle.setTextColor(ContextCompat.getColor(this, R.color.warning))
                binding.tvProtectionSummary.text = "Gạt công tắc bên phải để bật lại toàn bộ chế độ khóa"
                ImageViewCompat.setImageTintList(
                    binding.ivHeroIcon,
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.warning))
                )
            }
            !serviceActive -> {
                binding.cardHeroStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.danger_bg))
                binding.tvHeroTitle.text = "Cần bật Dịch vụ Trợ năng"
                binding.tvHeroTitle.setTextColor(ContextCompat.getColor(this, R.color.danger))
                binding.tvProtectionSummary.text = "Chạm 'Bật ngay' bên dưới để KidGuard bắt đầu bảo vệ"
                ImageViewCompat.setImageTintList(
                    binding.ivHeroIcon,
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.danger))
                )
            }
            prefs.isStudyModeActive() -> {
                binding.cardHeroStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.study_container))
                binding.tvHeroTitle.text = "Đang trong Giờ học tập trung"
                binding.tvHeroTitle.setTextColor(ContextCompat.getColor(this, R.color.on_primary_container))
                binding.tvProtectionSummary.text = "Còn ~${prefs.studyModeRemainingMinutes()} phút • Chỉ mở ứng dụng học tập"
                ImageViewCompat.setImageTintList(
                    binding.ivHeroIcon,
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.study_accent))
                )
            }
            prefs.isWithinBedtimeNow() -> {
                binding.cardHeroStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.bedtime_container))
                binding.tvHeroTitle.text = "Đang trong Giờ đi ngủ"
                binding.tvHeroTitle.setTextColor(ContextCompat.getColor(this, R.color.bedtime_accent))
                binding.tvProtectionSummary.text = "Khung giờ nghỉ ngơi ${prefs.formatBedtimeRange()}"
                ImageViewCompat.setImageTintList(
                    binding.ivHeroIcon,
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.bedtime_accent))
                )
            }
            else -> {
                binding.cardHeroStatus.setCardBackgroundColor(ContextCompat.getColor(this, R.color.primary_container))
                binding.tvHeroTitle.text = "Đang bảo vệ thiết bị"
                binding.tvHeroTitle.setTextColor(ContextCompat.getColor(this, R.color.on_primary_container))
                binding.tvProtectionSummary.text = if (activeUnlocks > 0) {
                    "$activeUnlocks ứng dụng đang được phụ huynh mở tạm thời"
                } else {
                    "Mọi quy tắc khóa ứng dụng, Web & Shorts đang hoạt động"
                }
                ImageViewCompat.setImageTintList(
                    binding.ivHeroIcon,
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.primary))
                )
            }
        }
    }

    private fun refreshLogs() {
        val logs = prefs.getBlockLogs()
        binding.tvBlockLogs.text = if (logs.isEmpty()) {
            "Chưa có lượt chặn nào."
        } else {
            logs.joinToString("\n")
        }
    }

    private fun onParentAuthenticatedSuccess(dialogToDismiss: AlertDialog?) {
        prefs.resetPinFailures()
        ParentAuthSession.grant()
        isParentAuthenticated = true
        activeModalType = MODAL_NONE
        binding.root.visibility = View.VISIBLE
        refreshSecurityUi()
        refreshStatus()
        refreshUsageStats()
        refreshLogs()
        dialogToDismiss?.dismiss()
        requestNotificationPermissionIfNeeded()
    }

    private fun wrapInDialogScroll(content: View): ScrollView {
        return ScrollView(this).apply {
            addView(content)
        }
    }

    private fun createOutlinedPinField(hintText: String, topMarginDp: Int = 0): Pair<TextInputLayout, TextInputEditText> {
        val til = TextInputLayout(
            this,
            null,
            com.google.android.material.R.attr.textInputOutlinedStyle
        ).apply {
            hint = hintText
            endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
            if (topMarginDp > 0) {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(topMarginDp)
                }
            }
        }
        val et = TextInputEditText(til.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(LockOverlayManager.PIN_LENGTH))
        }
        til.addView(et)
        return til to et
    }

    private fun showSetupPinDialog(
        isChange: Boolean,
        initialPin1: String = "",
        initialPin2: String = ""
    ) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(4))
        }

        val (tilPin1, etPin1) = createOutlinedPinField("Mã PIN 4 chữ số")
        val (tilPin2, etPin2) = createOutlinedPinField("Nhập lại mã PIN xác nhận", topMarginDp = 10)
        if (initialPin1.isNotEmpty()) etPin1.setText(initialPin1)
        if (initialPin2.isNotEmpty()) etPin2.setText(initialPin2)
        container.addView(tilPin1)
        container.addView(tilPin2)

        activeModalType = if (isChange) MODAL_CHANGE_PIN else MODAL_NONE
        draftPrimaryField = etPin1
        draftSecondaryField = etPin2
        draftTertiaryField = null

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (isChange) "Đổi mã PIN phụ huynh" else "Thiết lập mã PIN phụ huynh")
            .setMessage("Mã PIN 4 chữ số dùng để mở khóa ứng dụng, trình duyệt và bảng điều khiển KidGuard.")
            .setView(wrapInDialogScroll(container))
            .setCancelable(isChange)
            .setPositiveButton("Lưu mã PIN", null)
            .apply {
                if (isChange) {
                    setNegativeButton("Hủy") { _, _ -> activeModalType = MODAL_NONE }
                    setOnCancelListener { activeModalType = MODAL_NONE }
                }
            }
            .create()

        dialog.setOnDismissListener {
            if (activePinDialog === dialog) activePinDialog = null
            if (activeAuxDialog === dialog) activeAuxDialog = null
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                tilPin1.error = null
                tilPin2.error = null
                val p1 = etPin1.text?.toString()?.trim().orEmpty()
                val p2 = etPin2.text?.toString()?.trim().orEmpty()
                when {
                    p1.length != LockOverlayManager.PIN_LENGTH -> {
                        tilPin1.error = "Mã PIN phải đúng ${LockOverlayManager.PIN_LENGTH} chữ số"
                    }
                    p1 != p2 -> {
                        tilPin2.error = "Hai lần nhập PIN không khớp"
                    }
                    else -> {
                        val shouldIssueInitialRecovery = !isChange || !prefs.hasRecoveryCode()
                        prefs.setPin(p1)
                        activeModalType = MODAL_NONE
                        Toast.makeText(this, "Đã lưu mã PIN thành công", Toast.LENGTH_SHORT).show()
                        onParentAuthenticatedSuccess(dialog)
                        if (shouldIssueInitialRecovery) {
                            val rawRecovery = prefs.generateAndSaveRecoveryCode()
                            refreshSecurityUi()
                            showOneTimeRecoveryCodeDialog(rawRecovery)
                        }
                    }
                }
            }
        }
        if (isChange) {
            activeAuxDialog = dialog
        } else {
            activePinDialog = dialog
        }
        dialog.show()
    }

    private fun showOneTimeRecoveryCodeDialog(rawCode: String) {
        pendingOneTimeRecoveryCode = rawCode
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(8))
        }

        val tvNotice = TextView(this).apply {
            text = "Hãy chụp màn hình hoặc lưu lại mã dự phòng dưới đây ở nơi riêng tư. Mã này chỉ hiển thị một lần duy nhất để đặt lại khi bạn quên mã PIN:"
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
        }

        val codeBoxBg = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(ContextCompat.getColor(this@MainActivity, R.color.primary_container))
        }

        val tvCodeBox = TextView(this).apply {
            text = rawCode
            textSize = 22f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            minHeight = dp(60)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.on_primary_container))
            background = codeBoxBg
            setTextIsSelectable(true)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
            }
        }

        container.addView(tvNotice)
        container.addView(tvCodeBox)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Mã khôi phục PIN dự phòng")
            .setView(wrapInDialogScroll(container))
            .setCancelable(false)
            .setNeutralButton("Sao chép mã", null)
            .setPositiveButton("Tôi đã lưu an toàn") { dlg, _ ->
                pendingOneTimeRecoveryCode = null
                dlg.dismiss()
            }
            .create()

        dialog.setOnDismissListener {
            if (oneTimeRecoveryDialog === dialog) {
                oneTimeRecoveryDialog = null
            }
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("KidGuard Recovery Code", rawCode))
                Toast.makeText(this, "Đã sao chép mã khôi phục", Toast.LENGTH_SHORT).show()
            }
        }
        oneTimeRecoveryDialog = dialog
        dialog.show()
    }

    private fun showVerifyPinDialog(initialPin: String = "") {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(4))
        }

        val (tilPin, etPin) = createOutlinedPinField("Mã PIN 4 chữ số")
        if (initialPin.isNotEmpty()) etPin.setText(initialPin)
        activeModalType = MODAL_NONE
        draftPrimaryField = etPin
        draftSecondaryField = null
        draftTertiaryField = null

        val tvStatus = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.danger))
            textSize = 13f
            setPadding(0, dp(6), 0, 0)
            visibility = View.GONE
        }
        container.addView(tilPin)
        container.addView(tvStatus)

        val showBiometric = prefs.biometricUnlockEnabled && BiometricUnlockActivity.canUseBiometric(this)
        val btnDialogBiometric = MaterialButton(this).apply {
            text = "Mở nhanh bằng vân tay"
            cornerRadius = dp(24)
            minHeight = dp(48)
            elevation = 0f
            stateListAnimator = null
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this@MainActivity, R.color.primary_container)
            )
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.on_primary_container))
            setIconResource(R.drawable.ic_fingerprint)
            iconTint = ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.primary))
            iconPadding = dp(8)
            visibility = if (showBiometric) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        container.addView(btnDialogBiometric)

        val showRecovery = prefs.hasRecoveryCode()
        val btnDialogForgotPin = MaterialButton(
            this,
            null,
            com.google.android.material.R.attr.borderlessButtonStyle
        ).apply {
            text = "Quên mã PIN? Dùng mã khôi phục"
            minHeight = dp(44)
            visibility = if (showRecovery) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }
        container.addView(btnDialogForgotPin)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Xác thực phụ huynh")
            .setMessage("Nhập mã PIN hoặc chạm vân tay để mở cài đặt KidGuard.")
            .setView(wrapInDialogScroll(container))
            .setCancelable(false)
            .setPositiveButton("Mở khóa", null)
            .setNegativeButton("Thoát") { _, _ -> finish() }
            .create()

        dialog.setOnDismissListener {
            stopDialogCooldownTicker()
            if (activePinDialog === dialog) {
                activePinDialog = null
            }
        }

        btnDialogBiometric.setOnClickListener {
            promptParentBiometricForDashboard(dialog)
        }

        btnDialogForgotPin.setOnClickListener {
            dialog.dismiss()
            showRecoveryResetDialog()
        }

        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

            fun startDialogCooldown() {
                stopDialogCooldownTicker()
                val runnable = object : Runnable {
                    override fun run() {
                        val remSec = prefs.getPinCooldownRemainingSeconds()
                        if (remSec > 0) {
                            etPin.isEnabled = false
                            positiveBtn.isEnabled = false
                            tvStatus.visibility = View.VISIBLE
                            tvStatus.text =
                                "Nhập sai quá nhiều! Thử lại sau ${LockOverlayManager.formatCooldownWait(remSec)}"
                            mainHandler.postDelayed(this, 1000L)
                        } else {
                            etPin.isEnabled = true
                            positiveBtn.isEnabled = true
                            tvStatus.visibility = View.GONE
                            tvStatus.text = ""
                        }
                    }
                }
                dialogCooldownRunnable = runnable
                mainHandler.post(runnable)
            }

            if (prefs.getPinCooldownRemainingSeconds() > 0) {
                startDialogCooldown()
            } else if (showBiometric && !biometricAutoPromptedThisGate) {
                biometricAutoPromptedThisGate = true
                promptParentBiometricForDashboard(dialog)
            }

            positiveBtn.setOnClickListener {
                tilPin.error = null
                if (prefs.getPinCooldownRemainingSeconds() > 0) {
                    startDialogCooldown()
                    return@setOnClickListener
                }
                val pin = etPin.text?.toString()?.trim().orEmpty()
                if (pin.length != LockOverlayManager.PIN_LENGTH) {
                    tilPin.error = "Mã PIN gồm ${LockOverlayManager.PIN_LENGTH} chữ số"
                    return@setOnClickListener
                }
                if (prefs.verifyPin(pin)) {
                    onParentAuthenticatedSuccess(dialog)
                } else {
                    etPin.text?.clear()
                    val remaining = prefs.recordPinFailure("Màn hình cài đặt KidGuard")
                    refreshLogs()
                    if (remaining <= 0) {
                        startDialogCooldown()
                    } else {
                        tilPin.error = "Sai mã PIN • Còn $remaining lần thử"
                    }
                }
            }
        }

        activePinDialog = dialog
        dialog.show()
    }

    private fun promptParentBiometricForDashboard(gateDialog: AlertDialog) {
        if (!BiometricUnlockActivity.canUseBiometric(this)) return
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onParentAuthenticatedSuccess(gateDialog)
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Xác thực phụ huynh KidGuard")
            .setSubtitle("Mở bảng điều khiển quản trị KidGuard")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .setNegativeButtonText("Nhập mã PIN")
            .build()
        prompt.authenticate(promptInfo)
    }

    private fun showRecoveryResetDialog(
        initialRecovery: String = "",
        initialNewPin: String = "",
        initialConfirmPin: String = ""
    ) {
        binding.root.visibility = View.INVISIBLE
        activeModalType = MODAL_RECOVERY_RESET

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(4))
        }

        val tilRecoveryCode = TextInputLayout(
            this,
            null,
            com.google.android.material.R.attr.textInputOutlinedStyle
        ).apply {
            hint = "Mã khôi phục (VD: ABCD-EFGH)"
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
        }
        val etRecoveryCode = TextInputEditText(tilRecoveryCode.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            typeface = Typeface.MONOSPACE
            filters = arrayOf(InputFilter.LengthFilter(12))
            if (initialRecovery.isNotEmpty()) setText(initialRecovery)
        }
        tilRecoveryCode.addView(etRecoveryCode)

        val (tilNewPin, etNewPin) = createOutlinedPinField("Mã PIN 4 số mới", topMarginDp = 10)
        val (tilConfirmPin, etConfirmPin) = createOutlinedPinField("Nhập lại mã PIN mới", topMarginDp = 10)
        if (initialNewPin.isNotEmpty()) etNewPin.setText(initialNewPin)
        if (initialConfirmPin.isNotEmpty()) etConfirmPin.setText(initialConfirmPin)

        draftPrimaryField = etRecoveryCode
        draftSecondaryField = etNewPin
        draftTertiaryField = etConfirmPin

        val tvRecoveryError = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.danger))
            textSize = 13f
            setPadding(0, dp(8), 0, 0)
        }

        container.addView(tilRecoveryCode)
        container.addView(tilNewPin)
        container.addView(tilConfirmPin)
        container.addView(tvRecoveryError)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Khôi phục & Đặt lại mã PIN")
            .setMessage("Nhập mã khôi phục dự phòng (XXXX-XXXX) và chọn mã PIN 4 chữ số mới:")
            .setView(wrapInDialogScroll(container))
            .setCancelable(false)
            .setPositiveButton("Đặt lại PIN & Mở khóa", null)
            .setNegativeButton("Quay lại") { dlg, _ ->
                activeModalType = MODAL_NONE
                dlg.dismiss()
                showVerifyPinDialog()
            }
            .create()

        dialog.setOnDismissListener {
            stopDialogCooldownTicker()
            if (activePinDialog === dialog) {
                activePinDialog = null
            }
        }

        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

            fun startRecoveryCooldown() {
                stopDialogCooldownTicker()
                val runnable = object : Runnable {
                    override fun run() {
                        val remSec = prefs.getPinCooldownRemainingSeconds()
                        if (remSec > 0) {
                            etRecoveryCode.isEnabled = false
                            etNewPin.isEnabled = false
                            etConfirmPin.isEnabled = false
                            positiveBtn.isEnabled = false
                            tvRecoveryError.text =
                                "Tạm khóa xác thực! Thử lại sau ${LockOverlayManager.formatCooldownWait(remSec)}"
                            mainHandler.postDelayed(this, 1000L)
                        } else {
                            etRecoveryCode.isEnabled = true
                            etNewPin.isEnabled = true
                            etConfirmPin.isEnabled = true
                            positiveBtn.isEnabled = true
                            tvRecoveryError.text = ""
                        }
                    }
                }
                dialogCooldownRunnable = runnable
                mainHandler.post(runnable)
            }

            if (prefs.getPinCooldownRemainingSeconds() > 0) {
                startRecoveryCooldown()
            }

            positiveBtn.setOnClickListener {
                if (prefs.getPinCooldownRemainingSeconds() > 0) {
                    startRecoveryCooldown()
                    return@setOnClickListener
                }

                val rawCode = etRecoveryCode.text?.toString()?.trim().orEmpty()
                val p1 = etNewPin.text?.toString()?.trim().orEmpty()
                val p2 = etConfirmPin.text?.toString()?.trim().orEmpty()

                when {
                    rawCode.isEmpty() -> {
                        tvRecoveryError.text = "Vui lòng nhập mã khôi phục dự phòng"
                        return@setOnClickListener
                    }
                    p1.length != LockOverlayManager.PIN_LENGTH -> {
                        tvRecoveryError.text = "Mã PIN mới phải đúng ${LockOverlayManager.PIN_LENGTH} chữ số"
                        return@setOnClickListener
                    }
                    p1 != p2 -> {
                        tvRecoveryError.text = "Hai lần nhập mã PIN mới không khớp"
                        return@setOnClickListener
                    }
                }

                if (prefs.verifyRecoveryCode(rawCode)) {
                    prefs.setPin(p1)
                    activeModalType = MODAL_NONE
                    prefs.appendBlockLog("Đặt lại mã PIN phụ huynh bằng mã khôi phục")
                    Toast.makeText(
                        this,
                        "Đã đặt lại mã PIN phụ huynh thành công",
                        Toast.LENGTH_SHORT
                    ).show()
                    onParentAuthenticatedSuccess(dialog)
                } else {
                    val remaining = prefs.recordPinFailure("Khôi phục PIN tại Cài đặt")
                    refreshLogs()
                    if (remaining <= 0) {
                        startRecoveryCooldown()
                    } else {
                        tvRecoveryError.text = "Mã khôi phục không đúng • Còn $remaining lần thử"
                    }
                }
            }
        }

        activePinDialog = dialog
        dialog.show()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val REQ_POST_NOTIFICATIONS = 1001

        private const val MODAL_NONE = 0
        private const val MODAL_CHANGE_PIN = 1
        private const val MODAL_RECOVERY_RESET = 2
        private const val MODAL_MANAGE_DOMAINS = 3

        private const val STATE_PARENT_AUTHENTICATED = "state_parent_authenticated"
        private const val STATE_NAVIGATING_INTERNALLY = "state_navigating_internally"
        private const val STATE_BIOMETRIC_PROMPTED = "state_biometric_prompted"
        private const val STATE_PENDING_RECOVERY_CODE = "state_pending_recovery_code"
        private const val STATE_ACTIVE_MODAL = "state_active_modal"
        private const val STATE_DRAFT_1 = "state_draft_1"
        private const val STATE_DRAFT_2 = "state_draft_2"
        private const val STATE_DRAFT_3 = "state_draft_3"
    }
}
