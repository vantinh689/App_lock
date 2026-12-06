package com.kidguard.app

import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.kidguard.app.admin.GuardDeviceAdminReceiver
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.data.UnlockSessionManager
import com.kidguard.app.data.UsageStatsHelper
import com.kidguard.app.databinding.ActivityMainBinding
import com.kidguard.app.overlay.LockOverlayManager
import com.kidguard.app.service.GuardAccessibilityService
import com.kidguard.app.ui.AppPickerActivity

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: GuardPrefs
    private val mainHandler = Handler(Looper.getMainLooper())

    private var isParentAuthenticated = false
    private var navigatingInternally = false
    private var activePinDialog: AlertDialog? = null
    private var dialogCooldownRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = GuardPrefs(this)
        binding.root.visibility = View.INVISIBLE
        setupUi()
    }

    override fun onResume() {
        super.onResume()
        navigatingInternally = false
        refreshStatus()
        refreshBlockedAppsPreview()
        refreshStudyAndBedtimeUi()
        refreshUsageStats()
        refreshLogs()

        if (!isParentAuthenticated) {
            binding.root.visibility = View.INVISIBLE
            if (activePinDialog?.isShowing != true) {
                if (!prefs.hasPin()) {
                    showSetupPinDialog(isChange = false)
                } else {
                    showVerifyPinDialog()
                }
            }
        } else {
            binding.root.visibility = View.VISIBLE
        }
    }

    override fun onStop() {
        super.onStop()
        if (!navigatingInternally) {
            isParentAuthenticated = false
            binding.root.visibility = View.INVISIBLE
            stopDialogCooldownTicker()
            activePinDialog?.dismiss()
            activePinDialog = null
        }
    }

    override fun onDestroy() {
        stopDialogCooldownTicker()
        activePinDialog?.dismiss()
        activePinDialog = null
        super.onDestroy()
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
        }

        when (prefs.browserMode) {
            GuardPrefs.BROWSER_MODE_YOUTUBE_ONLY -> binding.rbBlockYouTubeOnly.isChecked = true
            else -> binding.rbBlockAllBrowser.isChecked = true
        }
        binding.rgBrowserMode.setOnCheckedChangeListener { _, checkedId ->
            prefs.browserMode = when (checkedId) {
                R.id.rbBlockYouTubeOnly -> GuardPrefs.BROWSER_MODE_YOUTUBE_ONLY
                else -> GuardPrefs.BROWSER_MODE_BLOCK_ALL
            }
        }

        when (prefs.unlockDurationMinutes) {
            5 -> binding.rbDur5.isChecked = true
            15 -> binding.rbDur15.isChecked = true
            30 -> binding.rbDur30.isChecked = true
            else -> binding.rbDurScreen.isChecked = true
        }
        binding.rgUnlockDuration.setOnCheckedChangeListener { _, checkedId ->
            prefs.unlockDurationMinutes = when (checkedId) {
                R.id.rbDur5 -> 5
                R.id.rbDur15 -> 15
                R.id.rbDur30 -> 30
                else -> 0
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
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnEnableUsageStats.setOnClickListener {
            UnlockSessionManager.grantTemporaryUnlock(GuardPrefs.SETTINGS_PACKAGE, 2)
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        binding.btnToggleDeviceAdmin.setOnClickListener {
            val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val adminComponent = GuardDeviceAdminReceiver.componentName(this)
            if (dpm.isAdminActive(adminComponent)) {
                AlertDialog.Builder(this)
                    .setTitle("Tắt chế độ chống gỡ cài đặt?")
                    .setMessage("Sau khi tắt quyền Quản trị thiết bị, bạn (hoặc người khác) sẽ có thể gỡ cài đặt KidGuard khỏi máy.")
                    .setPositiveButton("Tắt quyền") { _, _ ->
                        dpm.removeActiveAdmin(adminComponent)
                        Toast.makeText(this, "Đã tắt chống gỡ cài đặt", Toast.LENGTH_SHORT).show()
                        refreshStatus()
                    }
                    .setNegativeButton("Giữ nguyên", null)
                    .show()
            } else {
                UnlockSessionManager.grantTemporaryUnlock(GuardPrefs.SETTINGS_PACKAGE, 2)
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
            Toast.makeText(this, "Đã khóa lại tất cả ứng dụng!", Toast.LENGTH_SHORT).show()
            refreshStatus()
        }

        binding.btnChangePin.setOnClickListener {
            showSetupPinDialog(isChange = true)
        }

        binding.btnClearLogs.setOnClickListener {
            prefs.clearBlockLogs()
            refreshLogs()
        }
    }

    private fun startStudySession(minutes: Int) {
        prefs.startStudyMode(minutes)
        Toast.makeText(this, "Đã bật Chế độ Giờ học trong $minutes phút!", Toast.LENGTH_SHORT).show()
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
                "ĐANG BẬT (còn ~$rem phút) • Chỉ cho phép $studyCount ứng dụng học tập."
            binding.tvStudyModeStatus.setTextColor(ContextCompat.getColor(this, R.color.success))
            binding.btnStopStudyMode.visibility = View.VISIBLE
        } else {
            binding.tvStudyModeStatus.text =
                "Đang tắt • Danh sách học tập gồm $studyCount ứng dụng (Duolingo, Edupia, VioEdu...)."
            binding.tvStudyModeStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            binding.btnStopStudyMode.visibility = View.GONE
        }

        binding.btnBedtimeStart.text =
            "Bắt đầu: %02d:%02d".format(prefs.bedtimeStartHour, prefs.bedtimeStartMinute)
        binding.btnBedtimeEnd.text =
            "Kết thúc: %02d:%02d".format(prefs.bedtimeEndHour, prefs.bedtimeEndMinute)

        binding.tvBedtimeSummary.text = when {
            prefs.isWithinBedtimeNow() -> "ĐANG TRONG GIỜ NGỦ (${prefs.formatBedtimeRange()})"
            prefs.bedtimeEnabled -> "Đã bật lịch: ${prefs.formatBedtimeRange()}"
            else -> "Tự khóa YouTube & web trong khung giờ ngủ"
        }

        val domainCount = prefs.getBlockedDomains().size
        binding.btnManageDomains.text = "Quản lý tên miền web bị chặn ($domainCount tên miền)"
    }

    private fun showManageDomainsDialog() {
        val domains = prefs.getBlockedDomains().sorted()
        val etDomains = EditText(this).apply {
            setText(domains.joinToString("\n"))
            hint = "Mỗi dòng 1 tên miền (ví dụ: youtube.com)"
            minLines = 6
            maxLines = 12
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(40, 24, 40, 24)
        }

        AlertDialog.Builder(this)
            .setTitle("Danh sách tên miền web bị chặn")
            .setMessage("Mỗi dòng nhập 1 tên miền hoặc từ khóa URL (dùng khi chọn chế độ chỉ chặn tên miền trên trình duyệt):")
            .setView(etDomains)
            .setPositiveButton("Lưu danh sách") { _, _ ->
                val newSet = etDomains.text.toString()
                    .split("\n", ",")
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() }
                    .toSet()
                prefs.setBlockedDomains(newSet)
                refreshStudyAndBedtimeUi()
                Toast.makeText(this, "Đã lưu ${newSet.size} tên miền bị chặn", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun refreshUsageStats() {
        val hasPerm = UsageStatsHelper.hasUsageStatsPermission(this)
        if (!hasPerm) {
            binding.btnEnableUsageStats.visibility = View.VISIBLE
            binding.tvUsageHeader.text = "📊 Thời gian sử dụng hôm nay"
            binding.tvUsageStats.text =
                "Chưa cấp quyền Truy cập dữ liệu sử dụng. Bấm nút bên dưới để xem bé đã dùng từng app bao nhiêu phút hôm nay."
            return
        }

        binding.btnEnableUsageStats.visibility = View.GONE
        val (totalMinutes, rows) = UsageStatsHelper.getTodayTopUsage(this, limit = 8)
        binding.tvUsageHeader.text =
            "📊 Hôm nay: ${UsageStatsHelper.formatMinutes(totalMinutes)}"
        binding.tvUsageStats.text = if (rows.isEmpty()) {
            "Chưa ghi nhận thời gian sử dụng đáng kể hôm nay."
        } else {
            rows.joinToString("\n") { row ->
                "• ${row.label}: ${UsageStatsHelper.formatMinutes(row.minutes)}"
            }
        }
    }

    private fun refreshBlockedAppsPreview() {
        val blocked = prefs.getBlockedPackages()
        binding.tvBlockedAppsTitle.text = "Ứng dụng đang bị khóa (${blocked.size})"

        if (blocked.isEmpty()) {
            binding.tvBlockedAppsPreview.text = "Chưa chọn ứng dụng nào. Nhấn nút bên dưới để chọn."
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

        binding.tvBlockedAppsPreview.text = labels.joinToString(" • ")
    }

    private fun refreshStatus() {
        val serviceActive = GuardAccessibilityService.isRunning
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val deviceAdminActive = dpm.isAdminActive(GuardDeviceAdminReceiver.componentName(this))
        val activeUnlocks = UnlockSessionManager.activeUnlockCount()

        if (serviceActive) {
            binding.tvAccessibilityStatus.text = "Dịch vụ Trợ năng: Đang hoạt động ✓"
            binding.tvAccessibilityStatus.setTextColor(ContextCompat.getColor(this, R.color.success))
        } else {
            binding.tvAccessibilityStatus.text = "Dịch vụ Trợ năng: Chưa bật (bắt buộc)"
            binding.tvAccessibilityStatus.setTextColor(ContextCompat.getColor(this, R.color.danger))
        }

        if (deviceAdminActive) {
            binding.tvDeviceAdminStatus.text = "Chống gỡ cài đặt: Đang bật ✓"
            binding.tvDeviceAdminStatus.setTextColor(ContextCompat.getColor(this, R.color.success))
            binding.btnToggleDeviceAdmin.text = "Tắt chống gỡ"
        } else {
            binding.tvDeviceAdminStatus.text = "Chống gỡ cài đặt: Chưa bật"
            binding.tvDeviceAdminStatus.setTextColor(ContextCompat.getColor(this, R.color.danger))
            binding.btnToggleDeviceAdmin.text = "Bật chống gỡ"
        }

        binding.tvProtectionSummary.text = when {
            !prefs.isProtectionEnabled -> "Đang tạm tắt bảo vệ"
            !serviceActive -> "Cần bật Dịch vụ Trợ năng KidGuard để bắt đầu chặn"
            prefs.isStudyModeActive() -> "📚 Đang bật Chế độ Giờ học (còn ~${prefs.studyModeRemainingMinutes()}p)"
            prefs.isWithinBedtimeNow() -> "🌙 Đang trong lịch Giờ đi ngủ (${prefs.formatBedtimeRange()})"
            activeUnlocks > 0 -> "Đang bảo vệ • $activeUnlocks ứng dụng đang mở tạm thời"
            else -> "Đang bảo vệ toàn diện"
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

    private fun showSetupPinDialog(isChange: Boolean) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 24, 56, 8)
        }

        val etPin1 = createPinInput("Nhập mã PIN 4 chữ số")
        val etPin2 = createPinInput("Nhập lại mã PIN để xác nhận")
        container.addView(etPin1)
        container.addView(etPin2)

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (isChange) "Đổi mã PIN phụ huynh" else "Thiết lập mã PIN phụ huynh")
            .setMessage("Mã PIN 4 chữ số dùng để mở khóa YouTube, trình duyệt và cài đặt KidGuard.")
            .setView(container)
            .setCancelable(isChange)
            .setPositiveButton("Lưu PIN", null)
            .apply {
                if (isChange) setNegativeButton("Hủy", null)
            }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val p1 = etPin1.text.toString().trim()
                val p2 = etPin2.text.toString().trim()
                when {
                    p1.length != LockOverlayManager.PIN_LENGTH -> {
                        etPin1.error = "Mã PIN phải đúng ${LockOverlayManager.PIN_LENGTH} chữ số"
                    }
                    p1 != p2 -> {
                        etPin2.error = "Hai lần nhập PIN không khớp"
                    }
                    else -> {
                        prefs.setPin(p1)
                        isParentAuthenticated = true
                        binding.root.visibility = View.VISIBLE
                        Toast.makeText(this, "Đã lưu mã PIN thành công!", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                    }
                }
            }
        }
        if (!isChange) activePinDialog = dialog
        dialog.show()
    }

    private fun showVerifyPinDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 24, 56, 8)
        }
        val etPin = createPinInput("Nhập mã PIN 4 chữ số")
        val tvStatus = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.danger))
            textSize = 13f
            setPadding(4, 12, 4, 0)
        }
        container.addView(etPin)
        container.addView(tvStatus)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Xác nhận phụ huynh")
            .setMessage("Nhập mã PIN để quản lý cài đặt KidGuard.")
            .setView(container)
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
                            tvStatus.text = "Nhập sai quá nhiều! Thử lại sau ${remSec}s"
                            mainHandler.postDelayed(this, 1000L)
                        } else {
                            etPin.isEnabled = true
                            positiveBtn.isEnabled = true
                            tvStatus.text = ""
                        }
                    }
                }
                dialogCooldownRunnable = runnable
                mainHandler.post(runnable)
            }

            if (prefs.getPinCooldownRemainingSeconds() > 0) {
                startDialogCooldown()
            }

            positiveBtn.setOnClickListener {
                if (prefs.getPinCooldownRemainingSeconds() > 0) {
                    startDialogCooldown()
                    return@setOnClickListener
                }
                val pin = etPin.text.toString().trim()
                if (pin.length != LockOverlayManager.PIN_LENGTH) {
                    tvStatus.text = "Mã PIN gồm ${LockOverlayManager.PIN_LENGTH} chữ số"
                    return@setOnClickListener
                }
                if (prefs.verifyPin(pin)) {
                    prefs.resetPinFailures()
                    isParentAuthenticated = true
                    binding.root.visibility = View.VISIBLE
                    refreshLogs()
                    dialog.dismiss()
                } else {
                    etPin.text.clear()
                    val remaining = prefs.recordPinFailure("Màn hình cài đặt KidGuard")
                    refreshLogs()
                    if (remaining <= 0) {
                        startDialogCooldown()
                    } else {
                        tvStatus.text = "Sai mã PIN! Còn $remaining lần thử"
                    }
                }
            }
        }

        activePinDialog = dialog
        dialog.show()
    }

    private fun createPinInput(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(LockOverlayManager.PIN_LENGTH))
        }
    }
}
