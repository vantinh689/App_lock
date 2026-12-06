package com.kidguard.app.data

import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

object UnlockSessionManager {

    private const val UNTIL_SCREEN_OFF = Long.MAX_VALUE

    // packageName -> elapsedRealtime expiry (Long.MAX_VALUE = until screen off)
    private val unlockedUntil = ConcurrentHashMap<String, Long>()

    fun grantTemporaryUnlock(packageName: String, durationMinutes: Int) {
        val expiry = if (durationMinutes <= 0) {
            UNTIL_SCREEN_OFF
        } else {
            SystemClock.elapsedRealtime() + durationMinutes * 60_000L
        }
        unlockedUntil[packageName] = expiry
    }

    fun isTemporarilyUnlocked(packageName: String): Boolean {
        val expiry = unlockedUntil[packageName] ?: return false
        if (expiry == UNTIL_SCREEN_OFF) return true
        if (SystemClock.elapsedRealtime() < expiry) {
            return true
        }
        unlockedUntil.remove(packageName)
        return false
    }

    fun remainingMinutes(packageName: String): Int? {
        val expiry = unlockedUntil[packageName] ?: return null
        if (expiry == UNTIL_SCREEN_OFF) return 0
        val remainingMs = expiry - SystemClock.elapsedRealtime()
        if (remainingMs <= 0) {
            unlockedUntil.remove(packageName)
            return null
        }
        return ((remainingMs + 59_999L) / 60_000L).toInt()
    }

    fun activeUnlockCount(): Int {
        val now = SystemClock.elapsedRealtime()
        unlockedUntil.entries.removeIf { it.value != UNTIL_SCREEN_OFF && it.value <= now }
        return unlockedUntil.size
    }

    fun lockAllNow() {
        unlockedUntil.clear()
    }
}
