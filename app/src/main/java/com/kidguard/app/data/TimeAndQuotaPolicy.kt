package com.kidguard.app.data

object TimeAndQuotaPolicy {

    val ALLOWED_QUOTA_OPTIONS = listOf(0, 30, 60, 90, 120)

    fun isWithinBedtime(
        enabled: Boolean,
        nowHour: Int,
        nowMinute: Int,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int
    ): Boolean {
        if (!enabled) return false
        val nowMinutes = nowHour.coerceIn(0, 23) * 60 + nowMinute.coerceIn(0, 59)
        val startMinutes = startHour.coerceIn(0, 23) * 60 + startMinute.coerceIn(0, 59)
        val endMinutes = endHour.coerceIn(0, 23) * 60 + endMinute.coerceIn(0, 59)

        return if (startMinutes <= endMinutes) {
            nowMinutes in startMinutes until endMinutes
        } else {
            nowMinutes >= startMinutes || nowMinutes < endMinutes
        }
    }

    fun computeMonitoredUsageMinutes(
        usageMsByPkg: Map<String, Long>,
        exemptPackages: Set<String>,
        studyAllowedPackages: Set<String>
    ): Long {
        if (usageMsByPkg.isEmpty()) return 0L
        var totalMs = 0L
        for ((pkg, durationMs) in usageMsByPkg) {
            if (durationMs <= 0L) continue
            if (pkg in exemptPackages || pkg in studyAllowedPackages) continue
            totalMs += durationMs
        }
        return totalMs / 60_000L
    }

    fun isDailyQuotaExceeded(
        quotaMinutes: Int,
        candidatePkg: String,
        usageMsByPkg: Map<String, Long>,
        exemptPackages: Set<String>,
        studyAllowedPackages: Set<String>
    ): Boolean {
        if (quotaMinutes <= 0) return false
        if (candidatePkg in exemptPackages || candidatePkg in studyAllowedPackages) {
            return false
        }
        val usedMinutes = computeMonitoredUsageMinutes(
            usageMsByPkg = usageMsByPkg,
            exemptPackages = exemptPackages,
            studyAllowedPackages = studyAllowedPackages
        )
        return usedMinutes >= quotaMinutes
    }

    fun formatQuotaExceededReason(quotaMinutes: Int): String {
        return "Đã hết hạn mức $quotaMinutes phút hôm nay"
    }
}
