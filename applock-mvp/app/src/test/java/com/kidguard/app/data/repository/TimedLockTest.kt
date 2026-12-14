package com.kidguard.app.data.repository

import com.kidguard.app.data.local.db.toEntity
import com.kidguard.app.domain.model.LockedApp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimedLockTest {
    private val end = 15 * 60_000L
    private val timed = LockedApp("app", "App", true, lockUntilEpochMillis = end)

    @Test
    fun persistedLockEndsExactlyAtDeadline() {
        val restored = timed.toEntity().toDomain()
        assertEquals(timed, restored)
        assertTrue(restored.isLockedAt(end - 1))
        assertFalse(restored.isLockedAt(end))
        assertFalse(timed.copy(isLocked = false).isLockedAt(0))
        assertTrue(timed.copy(lockUntilEpochMillis = null).isLockedAt(end))
    }

    @Test
    fun timerCanBeCancelledAndReplaced() = runTest {
        var expired = false
        val first = launch {
            awaitExpiry(end) { testScheduler.currentTime }
            expired = true
        }
        advanceTimeBy(end / 2)
        first.cancel()
        launch {
            awaitExpiry(end * 2) { testScheduler.currentTime }
            expired = true
        }
        advanceTimeBy(end + end / 2)
        assertFalse(expired)
        runCurrent()
        assertTrue(expired)
    }

    @Test
    fun expiredLockNeedsNoWaitOnRestart() = runTest {
        awaitExpiry(end) { end + 1 }
        assertEquals(0L, testScheduler.currentTime)
    }
}
