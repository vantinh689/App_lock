package com.kidguard.app.core.system.accessibility

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Event-driven UsageStatsManager fallback resolver (zero background polling).
 * Invoked only on screen-unlock (ACTION_USER_PRESENT) or ambiguous window events.
 */
@Singleton
class ForegroundAppFallbackResolver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val usageStatsManager: UsageStatsManager
) {

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false
        @Suppress("DEPRECATION")
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun resolveRecentForegroundPackage(lookbackWindowMs: Long = 15_000L): String? {
        if (!hasUsageStatsPermission()) return null
        val now = System.currentTimeMillis()
        val start = (now - lookbackWindowMs).coerceAtLeast(0L)

        val events = runCatching { usageStatsManager.queryEvents(start, now) }.getOrNull()
            ?: return null

        val event = UsageEvents.Event()
        var latestPackage: String? = null
        var latestTimestamp = Long.MIN_VALUE

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            @Suppress("DEPRECATION")
            val isResumed = event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            if (isResumed && !event.packageName.isNullOrBlank() && event.timeStamp >= latestTimestamp) {
                latestTimestamp = event.timeStamp
                latestPackage = event.packageName
            }
        }
        return latestPackage
    }
}
