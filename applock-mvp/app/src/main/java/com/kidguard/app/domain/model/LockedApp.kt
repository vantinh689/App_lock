package com.kidguard.app.domain.model

data class LockedApp(
    val packageName: String,
    val appLabel: String,
    val isLocked: Boolean,
    val fakeCrashEnabled: Boolean = false,
    val category: AppCategory = AppCategory.OTHER,
    val updatedAtEpochMillis: Long = System.currentTimeMillis(),
    val lockUntilEpochMillis: Long? = null
) {
    fun isLockedAt(now: Long): Boolean =
        isLocked && (lockUntilEpochMillis == null || now < lockUntilEpochMillis)
}
