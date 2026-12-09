package com.kidguard.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import com.kidguard.app.security.DomainMatcher
import com.kidguard.app.security.PinSecurity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class GuardPrefs(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // --- PIN Security (PBKDF2WithHmacSHA256 + seamless SHA-256 v1 migration) ---
    fun hasPin(): Boolean = !prefs.getString(KEY_PIN_HASH, null).isNullOrEmpty()

    fun setPin(pin: String) {
        val record = PinSecurity.createPinRecord(pin)
        prefs.edit()
            .putString(KEY_PIN_SALT, record.saltBase64)
            .putString(KEY_PIN_HASH, record.hashHex)
            .putInt(KEY_PIN_HASH_VERSION, record.version)
            .putInt(KEY_PIN_ITERATIONS, record.iterations)
            .putInt(KEY_FAILED_PIN_ATTEMPTS, 0)
            .putInt(KEY_PIN_STRIKE_LEVEL, 0)
            .putInt(KEY_PIN_COOLDOWN_BOOT_COUNT, -1)
            .putLong(KEY_PIN_COOLDOWN_START_ELAPSED, 0L)
            .putLong(KEY_PIN_COOLDOWN_UNTIL, 0L)
            .putLong(KEY_PIN_COOLDOWN_END_WALL, 0L)
            .apply()
    }

    fun verifyPin(pin: String): Boolean {
        val storedSalt = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val storedHash = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val storedVersion = prefs.getInt(KEY_PIN_HASH_VERSION, PinSecurity.HASH_VERSION_LEGACY_SHA256)
        val storedIterations = prefs.getInt(KEY_PIN_ITERATIONS, PinSecurity.PBKDF2_ITERATIONS)

        val result = PinSecurity.verifyPinWithMigration(
            pin = pin,
            storedHashHex = storedHash,
            storedSaltBase64 = storedSalt,
            storedVersion = storedVersion,
            storedIterations = storedIterations
        )
        if (result.matched && result.upgradedRecord != null) {
            val upgraded = result.upgradedRecord
            prefs.edit()
                .putString(KEY_PIN_SALT, upgraded.saltBase64)
                .putString(KEY_PIN_HASH, upgraded.hashHex)
                .putInt(KEY_PIN_HASH_VERSION, upgraded.version)
                .putInt(KEY_PIN_ITERATIONS, upgraded.iterations)
                .apply()
        }
        return result.matched
    }

    // --- Offline Parent Recovery Code (XXXX-XXXX) ---
    fun hasRecoveryCode(): Boolean {
        return !prefs.getString(KEY_RECOVERY_HASH, null).isNullOrEmpty() &&
            !prefs.getString(KEY_RECOVERY_SALT, null).isNullOrEmpty()
    }

    fun generateAndSaveRecoveryCode(): String {
        val rawCode = PinSecurity.generateRecoveryCode()
        val record = PinSecurity.createRecoveryRecord(rawCode)
        prefs.edit()
            .putString(KEY_RECOVERY_HASH, record.hashHex)
            .putString(KEY_RECOVERY_SALT, record.saltBase64)
            .putInt(KEY_RECOVERY_ITERATIONS, record.iterations)
            .apply()
        return rawCode
    }

    fun verifyRecoveryCode(candidateInput: String): Boolean {
        val storedHash = prefs.getString(KEY_RECOVERY_HASH, null) ?: return false
        val storedSalt = prefs.getString(KEY_RECOVERY_SALT, null) ?: return false
        val storedIterations = prefs.getInt(KEY_RECOVERY_ITERATIONS, PinSecurity.PBKDF2_ITERATIONS)
        return PinSecurity.verifyRecoveryCode(
            candidateInput = candidateInput,
            storedHashHex = storedHash,
            storedSaltBase64 = storedSalt,
            storedIterations = storedIterations
        )
    }

    private fun readSystemBootCount(): Int {
        return try {
            Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
        } catch (_: Exception) {
            -1
        }
    }

    private fun loadLockoutState(): PinSecurity.LockoutState {
        return PinSecurity.LockoutState(
            failedAttempts = prefs.getInt(KEY_FAILED_PIN_ATTEMPTS, 0),
            strikeLevel = prefs.getInt(KEY_PIN_STRIKE_LEVEL, 0),
            cooldownStartElapsed = prefs.getLong(KEY_PIN_COOLDOWN_START_ELAPSED, 0L),
            cooldownEndElapsed = prefs.getLong(KEY_PIN_COOLDOWN_UNTIL, 0L),
            cooldownEndWall = prefs.getLong(KEY_PIN_COOLDOWN_END_WALL, 0L),
            bootCount = prefs.getInt(KEY_PIN_COOLDOWN_BOOT_COUNT, -1)
        )
    }

    private fun saveLockoutState(state: PinSecurity.LockoutState) {
        prefs.edit()
            .putInt(KEY_FAILED_PIN_ATTEMPTS, state.failedAttempts)
            .putInt(KEY_PIN_STRIKE_LEVEL, state.strikeLevel)
            .putInt(KEY_PIN_COOLDOWN_BOOT_COUNT, state.bootCount)
            .putLong(KEY_PIN_COOLDOWN_START_ELAPSED, state.cooldownStartElapsed)
            .putLong(KEY_PIN_COOLDOWN_UNTIL, state.cooldownEndElapsed)
            .putLong(KEY_PIN_COOLDOWN_END_WALL, state.cooldownEndWall)
            .apply()
    }

    /**
     * Records a failed PIN or Recovery Code attempt across LockOverlayManager,
     * BiometricUnlockActivity, and MainActivity with progressive backoff (60s -> 5m -> 15m).
     * Returns remaining attempts before cooldown (0 means cooldown was just triggered).
     */
    fun recordPinFailure(sourceLabel: String): Int {
        val result = PinSecurity.recordFailedAttempt(
            current = loadLockoutState(),
            nowElapsed = SystemClock.elapsedRealtime(),
            nowWall = System.currentTimeMillis(),
            bootCount = readSystemBootCount()
        )
        saveLockoutState(result.newState)
        if (result.remainingAttempts == 0) {
            val lockSec = result.triggeredCooldownMs / 1000L
            appendBlockLog(
                "Cảnh báo: Nhập sai xác thực $MAX_FAILED_PIN_ATTEMPTS lần tại $sourceLabel (khóa ${lockSec}s)"
            )
        }
        return result.remainingAttempts
    }

    fun resetPinFailures() {
        saveLockoutState(PinSecurity.LockoutState())
    }

    fun getPinCooldownRemainingSeconds(): Int {
        return PinSecurity.computeCooldownRemainingSeconds(
            state = loadLockoutState(),
            nowElapsed = SystemClock.elapsedRealtime(),
            nowWall = System.currentTimeMillis(),
            bootCount = readSystemBootCount()
        )
    }

    // --- Core Toggles ---
    var isProtectionEnabled: Boolean
        get() = prefs.getBoolean(KEY_PROTECTION_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_PROTECTION_ENABLED, value).apply()

    var browserMode: Int
        get() = prefs.getInt(KEY_BROWSER_MODE, BROWSER_MODE_BLOCK_ALL)
        set(value) = prefs.edit().putInt(KEY_BROWSER_MODE, value).apply()

    var protectSettings: Boolean
        get() = prefs.getBoolean(KEY_PROTECT_SETTINGS, true)
        set(value) = prefs.edit().putBoolean(KEY_PROTECT_SETTINGS, value).apply()

    var biometricUnlockEnabled: Boolean
        get() = prefs.getBoolean(KEY_BIOMETRIC_UNLOCK_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_BIOMETRIC_UNLOCK_ENABLED, value).apply()

    var dailyQuotaMinutes: Int
        get() = prefs.getInt(KEY_DAILY_QUOTA_MINUTES, 0)
        set(value) {
            val normalized = if (value in TimeAndQuotaPolicy.ALLOWED_QUOTA_OPTIONS) {
                value
            } else {
                value.coerceAtLeast(0)
            }
            prefs.edit().putInt(KEY_DAILY_QUOTA_MINUTES, normalized).apply()
        }

    var unlockDurationMinutes: Int
        get() = prefs.getInt(KEY_UNLOCK_DURATION_MIN, 15)
        set(value) = prefs.edit().putInt(KEY_UNLOCK_DURATION_MIN, value).apply()

    // --- Anti-Peek ---
    var randomizeKeypad: Boolean
        get() = prefs.getBoolean(KEY_RANDOMIZE_KEYPAD, true)
        set(value) = prefs.edit().putBoolean(KEY_RANDOMIZE_KEYPAD, value).apply()

    // --- YouTube Shorts & Custom Web Domains ---
    var blockYouTubeShorts: Boolean
        get() = prefs.getBoolean(KEY_BLOCK_YOUTUBE_SHORTS, true)
        set(value) = prefs.edit().putBoolean(KEY_BLOCK_YOUTUBE_SHORTS, value).apply()

    fun getBlockedDomains(): Set<String> {
        val stored = prefs.getStringSet(KEY_BLOCKED_DOMAINS, null)
        return stored?.toSet() ?: DEFAULT_BLOCKED_DOMAINS
    }

    fun setBlockedDomains(domains: Set<String>) {
        val cleaned = domains
            .map { DomainMatcher.normalizeDomainEntry(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        prefs.edit().putStringSet(KEY_BLOCKED_DOMAINS, cleaned).apply()
    }

    // --- Blocked & Study Apps ---
    fun getBlockedPackages(): Set<String> {
        val stored = prefs.getStringSet(KEY_BLOCKED_PACKAGES, null)
        return stored?.toSet() ?: DEFAULT_BLOCKED_PACKAGES
    }

    fun setBlockedPackages(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, packages.toSet()).apply()
    }

    fun getStudyAllowedPackages(): Set<String> {
        val stored = prefs.getStringSet(KEY_STUDY_ALLOWED_PACKAGES, null)
        return stored?.toSet() ?: DEFAULT_STUDY_PACKAGES
    }

    fun setStudyAllowedPackages(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_STUDY_ALLOWED_PACKAGES, packages.toSet()).apply()
    }

    fun isPackageBlocked(packageName: String): Boolean {
        if (packageName == SETTINGS_PACKAGE && protectSettings) return true
        return getBlockedPackages().contains(packageName)
    }

    // --- Study Mode (monotonic clock immune to manual time changes + wall fallback across reboot) ---
    fun startStudyMode(durationMinutes: Int) {
        val durationMs = durationMinutes * 60_000L
        val nowElapsed = SystemClock.elapsedRealtime()
        val endElapsed = nowElapsed + durationMs
        val endWall = System.currentTimeMillis() + durationMs
        prefs.edit()
            .putLong(KEY_STUDY_MODE_START_ELAPSED, nowElapsed)
            .putLong(KEY_STUDY_MODE_END_ELAPSED, endElapsed)
            .putLong(KEY_STUDY_MODE_END_TIME, endWall)
            .apply()
        UnlockSessionManager.lockAllNow()
        appendBlockLog("Bật Chế độ Giờ học ($durationMinutes phút)")
    }

    fun stopStudyMode() {
        prefs.edit()
            .remove(KEY_STUDY_MODE_START_ELAPSED)
            .remove(KEY_STUDY_MODE_END_ELAPSED)
            .remove(KEY_STUDY_MODE_END_TIME)
            .apply()
    }

    private fun studyModeRemainingMs(): Long {
        val endWall = prefs.getLong(KEY_STUDY_MODE_END_TIME, 0L)
        if (endWall <= 0L) return 0L

        val startElapsed = prefs.getLong(KEY_STUDY_MODE_START_ELAPSED, 0L)
        val endElapsed = prefs.getLong(KEY_STUDY_MODE_END_ELAPSED, 0L)
        val nowElapsed = SystemClock.elapsedRealtime()

        // Same boot session -> use monotonic clock (cannot be bypassed by changing system clock)
        val remMs = if (endElapsed > 0L && nowElapsed >= startElapsed) {
            endElapsed - nowElapsed
        } else {
            // Device rebooted since Study Mode started -> fall back to wall clock
            endWall - System.currentTimeMillis()
        }

        if (remMs <= 0L) {
            stopStudyMode()
            return 0L
        }
        return remMs
    }

    fun isStudyModeActive(): Boolean = studyModeRemainingMs() > 0L

    fun studyModeRemainingMinutes(): Int {
        val remMs = studyModeRemainingMs()
        if (remMs <= 0L) return 0
        return ((remMs + 59_999L) / 60_000L).toInt()
    }

    // --- Bedtime Schedule (auto-lock during sleep hours) ---
    var bedtimeEnabled: Boolean
        get() = prefs.getBoolean(KEY_BEDTIME_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_BEDTIME_ENABLED, value).apply()

    var bedtimeStartHour: Int
        get() = prefs.getInt(KEY_BEDTIME_START_HOUR, 21)
        set(value) = prefs.edit().putInt(KEY_BEDTIME_START_HOUR, value.coerceIn(0, 23)).apply()

    var bedtimeStartMinute: Int
        get() = prefs.getInt(KEY_BEDTIME_START_MIN, 0)
        set(value) = prefs.edit().putInt(KEY_BEDTIME_START_MIN, value.coerceIn(0, 59)).apply()

    var bedtimeEndHour: Int
        get() = prefs.getInt(KEY_BEDTIME_END_HOUR, 7)
        set(value) = prefs.edit().putInt(KEY_BEDTIME_END_HOUR, value.coerceIn(0, 23)).apply()

    var bedtimeEndMinute: Int
        get() = prefs.getInt(KEY_BEDTIME_END_MIN, 0)
        set(value) = prefs.edit().putInt(KEY_BEDTIME_END_MIN, value.coerceIn(0, 59)).apply()

    fun isWithinBedtimeNow(): Boolean {
        val cal = Calendar.getInstance()
        return TimeAndQuotaPolicy.isWithinBedtime(
            enabled = bedtimeEnabled,
            nowHour = cal.get(Calendar.HOUR_OF_DAY),
            nowMinute = cal.get(Calendar.MINUTE),
            startHour = bedtimeStartHour,
            startMinute = bedtimeStartMinute,
            endHour = bedtimeEndHour,
            endMinute = bedtimeEndMinute
        )
    }

    fun formatBedtimeRange(): String {
        return "%02d:%02d – %02d:%02d".format(
            bedtimeStartHour,
            bedtimeStartMinute,
            bedtimeEndHour,
            bedtimeEndMinute
        )
    }

    // --- Logs ---
    fun appendBlockLog(message: String) {
        val timestamp = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).format(Date())
        val entry = "$timestamp • $message"
        val current = getBlockLogs().toMutableList()
        current.add(0, entry)
        val trimmed = current.take(MAX_LOG_ENTRIES)
        prefs.edit().putString(KEY_BLOCK_LOGS, trimmed.joinToString("\n")).apply()
    }

    fun getBlockLogs(): List<String> {
        val raw = prefs.getString(KEY_BLOCK_LOGS, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").filter { it.isNotBlank() }
    }

    fun clearBlockLogs() {
        prefs.edit().remove(KEY_BLOCK_LOGS).apply()
    }

    companion object {
        private const val PREFS_NAME = "kid_guard_prefs"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_HASH_VERSION = "pin_hash_version"
        private const val KEY_PIN_ITERATIONS = "pin_iterations"
        private const val KEY_RECOVERY_HASH = "recovery_code_hash"
        private const val KEY_RECOVERY_SALT = "recovery_code_salt"
        private const val KEY_RECOVERY_ITERATIONS = "recovery_code_iterations"
        private const val KEY_FAILED_PIN_ATTEMPTS = "failed_pin_attempts"
        private const val KEY_PIN_STRIKE_LEVEL = "pin_strike_level"
        private const val KEY_PIN_COOLDOWN_BOOT_COUNT = "pin_cooldown_boot_count"
        private const val KEY_PIN_COOLDOWN_START_ELAPSED = "pin_cooldown_start_elapsed"
        private const val KEY_PIN_COOLDOWN_UNTIL = "pin_cooldown_until"
        private const val KEY_PIN_COOLDOWN_END_WALL = "pin_cooldown_end_wall"
        private const val KEY_PROTECTION_ENABLED = "protection_enabled"
        private const val KEY_BROWSER_MODE = "browser_mode"
        private const val KEY_PROTECT_SETTINGS = "protect_settings"
        private const val KEY_BIOMETRIC_UNLOCK_ENABLED = "biometric_unlock_enabled"
        private const val KEY_DAILY_QUOTA_MINUTES = "daily_quota_minutes"
        private const val KEY_UNLOCK_DURATION_MIN = "unlock_duration_min"
        private const val KEY_BLOCKED_PACKAGES = "blocked_packages"
        private const val KEY_STUDY_ALLOWED_PACKAGES = "study_allowed_packages"
        private const val KEY_STUDY_MODE_START_ELAPSED = "study_mode_start_elapsed"
        private const val KEY_STUDY_MODE_END_ELAPSED = "study_mode_end_elapsed"
        private const val KEY_STUDY_MODE_END_TIME = "study_mode_end_time"
        private const val KEY_RANDOMIZE_KEYPAD = "randomize_keypad"
        private const val KEY_BLOCK_YOUTUBE_SHORTS = "block_youtube_shorts"
        private const val KEY_BLOCKED_DOMAINS = "blocked_domains"
        private const val KEY_BEDTIME_ENABLED = "bedtime_enabled"
        private const val KEY_BEDTIME_START_HOUR = "bedtime_start_hour"
        private const val KEY_BEDTIME_START_MIN = "bedtime_start_min"
        private const val KEY_BEDTIME_END_HOUR = "bedtime_end_hour"
        private const val KEY_BEDTIME_END_MIN = "bedtime_end_min"
        private const val KEY_BLOCK_LOGS = "block_logs"

        private const val MAX_LOG_ENTRIES = 30
        const val MAX_FAILED_PIN_ATTEMPTS = 3
        const val PIN_COOLDOWN_MS = 60_000L

        const val BROWSER_MODE_BLOCK_ALL = 0
        const val BROWSER_MODE_BLOCK_DOMAINS = 1
        const val BROWSER_MODE_YOUTUBE_ONLY = BROWSER_MODE_BLOCK_DOMAINS

        const val SETTINGS_PACKAGE = "com.android.settings"
        const val YOUTUBE_PACKAGE = "com.google.android.youtube"

        val KNOWN_BROWSER_PACKAGES = setOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.sec.android.app.sbrowser",
            "com.sec.kidsplat.kidsbrowser",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.brave.browser",
            "com.coccoc.trinhduyet",
            "com.UCMobile.intl",
            "com.duckduckgo.mobile.android"
        )

        val DEFAULT_BLOCKED_PACKAGES = setOf(
            "com.google.android.youtube",
            "com.android.chrome",
            "com.google.android.googlequicksearchbox",
            "com.sec.kidsplat.kidsbrowser",
            "com.google.android.apps.bard"
        )

        val DEFAULT_STUDY_PACKAGES = setOf(
            "com.duolingo",
            "com.edupia.app.english.kid",
            "com.edupia.babilala",
            "com.learninga_z.onyourown",
            "org.khankids.android",
            "vn.edu.vioedu.student",
            "us.zoom.videomeetings",
            "com.samsung.android.app.notes",
            "com.sec.android.app.popupcalculator"
        )

        val DEFAULT_BLOCKED_DOMAINS = setOf(
            "youtube.com",
            "youtu.be",
            "youtube-nocookie.com",
            "tiktok.com",
            "facebook.com",
            "fb.watch"
        )
    }
}
