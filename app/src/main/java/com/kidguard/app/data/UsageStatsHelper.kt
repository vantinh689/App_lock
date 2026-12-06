package com.kidguard.app.data

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import java.util.Calendar

data class AppUsageRow(
    val packageName: String,
    val label: String,
    val minutes: Long
)

object UsageStatsHelper {

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun getTodayTopUsage(context: Context, limit: Int = 8): Pair<Long, List<AppUsageRow>> {
        if (!hasUsageStatsPermission(context)) return 0L to emptyList()

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startTime = cal.timeInMillis
        val endTime = System.currentTimeMillis()

        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, endTime)
            ?: return 0L to emptyList()

        val aggregated = HashMap<String, Long>()
        for (item in stats) {
            val fgMs = item.totalTimeInForeground
            if (fgMs >= 60_000L && item.packageName != context.packageName) {
                aggregated[item.packageName] = (aggregated[item.packageName] ?: 0L) + fgMs
            }
        }

        val pm = context.packageManager
        val rows = aggregated.entries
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
