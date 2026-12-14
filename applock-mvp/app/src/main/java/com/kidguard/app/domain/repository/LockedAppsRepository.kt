package com.kidguard.app.domain.repository

import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.LockedApp
import kotlinx.coroutines.flow.Flow

interface LockedAppsRepository {
    /** All tracked apps in Room (both locked and previously configured). */
    val allTrackedAppsFlow: Flow<List<LockedApp>>

    /**
     * Active locked apps indexed by packageName for O(1) in-memory lookup
     * inside AppLockAccessibilityService without blocking the Main thread.
     */
    val activeLockedAppsMapFlow: Flow<Map<String, LockedApp>>

    suspend fun setAppLockState(
        packageName: String,
        appLabel: String,
        isLocked: Boolean,
        fakeCrashEnabled: Boolean = false,
        category: AppCategory = AppCategory.OTHER,
        durationMinutes: Int? = null
    )

    suspend fun setFakeCrashEnabled(packageName: String, enabled: Boolean)

    suspend fun upsertSuggestedApps(apps: List<LockedApp>)

    suspend fun getLockedApp(packageName: String): LockedApp?
}
