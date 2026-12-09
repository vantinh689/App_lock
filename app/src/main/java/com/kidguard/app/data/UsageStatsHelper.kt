package com.kidguard.app.data

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.util.Calendar

data class AppUsageRow(
    val packageName: String,
    val label: String,
    val minutes: Long
)

object UsageStatsHelper {

    const val USAGE_CACHE_TTL_MS = 30_000L

    @Volatile
    private var cachedUsageMs: Map<String, Long> = emptyMap()

    @Volatile
    private var cachedAtElapsed: Long = 0L

    @Volatile
    private var cachedDayKey: Int = -1

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    @Synchronized
    fun getCachedTodayUsageMs(context: Context, forceRefresh: Boolean = false): Map<String, Long> {
        if (!hasUsageStatsPermission(context)) {
            cachedUsageMs = emptyMap()
            cachedAtElapsed = 0L
            cachedDayKey = -1
            return emptyMap()
        }

        val nowCal = Calendar.getInstance()
        val todayKey = nowCal.get(Calendar.YEAR) * 1000 + nowCal.get(Calendar.DAY_OF_YEAR)
        val nowElapsed = SystemClock.elapsedRealtime()

        if (!forceRefresh &&
            cachedDayKey == todayKey &&
            cachedAtElapsed > 0L &&
            nowElapsed >= cachedAtElapsed &&
            nowElapsed - cachedAtElapsed < USAGE_CACHE_TTL_MS
        ) {
            return cachedUsageMs
        }

        val startOfDayCal = (nowCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startTime = startOfDayCal.timeInMillis
        val endTime = System.currentTimeMillis().coerceAtLeast(startTime)

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, endTime)
        if (stats.isNullOrEmpty()) {
            cachedUsageMs = emptyMap()
            cachedAtElapsed = nowElapsed
            cachedDayKey = todayKey
            return emptyMap()
        }

        val aggregated = HashMap<String, Long>()
        for (item in stats) {
            val fgMs = item.totalTimeInForeground
            if (fgMs > 0L &&
                item.lastTimeUsed >= startTime &&
                item.packageName != context.packageName
            ) {
                aggregated[item.packageName] = (aggregated[item.packageName] ?: 0L) + fgMs
            }
        }

        val snapshot = aggregated.toMap()
        cachedUsageMs = snapshot
        cachedAtElapsed = nowElapsed
        cachedDayKey = todayKey
        return snapshot
    }

    fun getTodayTopUsage(context: Context, limit: Int = 8): Pair<Long, List<AppUsageRow>> {
        if (!hasUsageStatsPermission(context)) return 0L to emptyList()

        val usageByPkg = getCachedTodayUsageMs(context, forceRefresh = true)
        if (usageByPkg.isEmpty()) return 0L to emptyList()

        val pm = context.packageManager
        val rows = usageByPkg.entries
            .mapNotNull { (pkg, ms) ->
                val minutes = ms / 60_000L
                if (minutes <= 0L) return@mapNotNull null
                val label = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (_: PackageManager.NameNotFoundException) {
                    return@mapNotNull null
                }
                AppUsageRow(pkg, label, minutes)
            }
            .sortedByDescending { it.minutes }

        val totalMinutes = rows.sumOf { it.minutes }
        return totalMinutes to rows.take(limit)
    }

    fun formatMinutes(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}g ${m}p"
            h > 0 -> "${h}g"
            else -> "${m}p"
        }
    }
}
