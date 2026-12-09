package com.kidguard.app.data

import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

object UnlockSessionManager {

    private const val UNTIL_SCREEN_OFF = Long.MAX_VALUE

    // packageName -> elapsedRealtime expiry (Long.MAX_VALUE = until screen off)
    private val unlockedUntil = ConcurrentHashMap<String, Long>()

    @Volatile
    var onSessionChanged: (() -> Unit)? = null

    fun grantTemporaryUnlock(
        packageName: String,
        durationMinutes: Int,
        nowElapsed: Long = SystemClock.elapsedRealtime()
    ) {
        val expiry = if (durationMinutes <= 0) {
            UNTIL_SCREEN_OFF
        } else {
            nowElapsed + durationMinutes * 60_000L
        }
        unlockedUntil[packageName] = expiry
        onSessionChanged?.invoke()
    }

    fun isTemporarilyUnlocked(
        packageName: String,
        nowElapsed: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        val expiry = unlockedUntil[packageName] ?: return false
        if (expiry == UNTIL_SCREEN_OFF) return true
        if (nowElapsed < expiry) {
            return true
        }
        unlockedUntil.remove(packageName)
        return false
    }

    /**
     * Returns milliseconds until the soonest timed unlock expires, or null if none exist.
     */
    fun nextTimedExpiryDelayMs(nowElapsed: Long = SystemClock.elapsedRealtime()): Long? {
        unlockedUntil.entries.removeIf { it.value != UNTIL_SCREEN_OFF && it.value <= nowElapsed }
        val soonestExpiry = unlockedUntil.values
            .filter { it != UNTIL_SCREEN_OFF }
            .minOrNull() ?: return null
        return (soonestExpiry - nowElapsed).coerceAtLeast(100L)
    }

    fun activeUnlockCount(nowElapsed: Long = SystemClock.elapsedRealtime()): Int {
        unlockedUntil.entries.removeIf { it.value != UNTIL_SCREEN_OFF && it.value <= nowElapsed }
        return unlockedUntil.size
    }

    /**
     * Called when screen turns off: clears only "until screen off" sessions,
     * preserving active 5m / 15m / 30m timed unlocks.
     */
    fun onScreenOff() {
        val removed = unlockedUntil.entries.removeIf { it.value == UNTIL_SCREEN_OFF }
        if (removed) {
            onSessionChanged?.invoke()
        }
    }

    fun lockAllNow() {
        unlockedUntil.clear()
        onSessionChanged?.invoke()
    }
}
