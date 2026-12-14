package com.kidguard.app.data.repository

import com.kidguard.app.data.local.db.LockedAppDao
import com.kidguard.app.data.local.db.LockedAppEntity
import com.kidguard.app.data.local.db.toEntity
import com.kidguard.app.di.ApplicationScope
import com.kidguard.app.di.IoDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.LockedApp
import com.kidguard.app.domain.repository.LockedAppsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LockedAppsRepositoryImpl @Inject constructor(
    @ApplicationScope appScope: CoroutineScope,
    private val lockedAppDao: LockedAppDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : LockedAppsRepository {

    override val allTrackedAppsFlow: Flow<List<LockedApp>> =
        lockedAppDao.observeAllApps().map { list ->
            list.map(LockedAppEntity::toDomain)
        }

    override val activeLockedAppsMapFlow: Flow<Map<String, LockedApp>> =
        lockedAppDao.observeActiveLockedApps().map { list ->
            list.associate { entity -> entity.packageName to entity.toDomain() }
        }

    init {
        appScope.launch(ioDispatcher) {
            // Room restarts this wait when a timer is added, replaced or cancelled.
            lockedAppDao.observeActiveLockedApps().collectLatest { apps ->
                val end = apps.mapNotNull { it.lockUntilEpochMillis }.minOrNull()
                    ?: return@collectLatest
                awaitExpiry(end, System::currentTimeMillis)
                // Check the current deadline in SQL in case the user changed the lock.
                lockedAppDao.expireLocks(System.currentTimeMillis())
            }
        }
    }

    override suspend fun setAppLockState(
        packageName: String,
        appLabel: String,
        isLocked: Boolean,
        fakeCrashEnabled: Boolean,
        category: AppCategory,
        durationMinutes: Int?
    ) = withContext(ioDispatcher) {
        val existing = lockedAppDao.getByPackageName(packageName)
        require(durationMinutes == null || (isLocked && durationMinutes > 0))
        val now = System.currentTimeMillis()
        val entity = LockedAppEntity(
            packageName = packageName,
            appLabel = appLabel.ifBlank { existing?.appLabel ?: packageName },
            isLocked = isLocked,
            fakeCrashEnabled = existing?.fakeCrashEnabled ?: fakeCrashEnabled,
            categoryName = (existing?.categoryName ?: category.name),
            updatedAtEpochMillis = now,
            lockUntilEpochMillis = durationMinutes?.let { now + it * 60_000L }
        )
        lockedAppDao.upsertApp(entity)
    }

    override suspend fun setFakeCrashEnabled(
        packageName: String,
        enabled: Boolean
    ) = withContext(ioDispatcher) {
        val now = System.currentTimeMillis()
        val existing = lockedAppDao.getByPackageName(packageName)
        if (existing != null) {
            lockedAppDao.updateFakeCrash(packageName, enabled, now)
        } else {
            lockedAppDao.upsertApp(
                LockedAppEntity(
                    packageName = packageName,
                    appLabel = packageName,
                    isLocked = true,
                    fakeCrashEnabled = enabled,
                    categoryName = AppCategory.OTHER.name,
                    updatedAtEpochMillis = now
                )
            )
        }
    }

    override suspend fun upsertSuggestedApps(apps: List<LockedApp>) = withContext(ioDispatcher) {
        if (apps.isEmpty()) return@withContext
        lockedAppDao.upsertApps(apps.map { it.toEntity() })
    }

    override suspend fun getLockedApp(packageName: String): LockedApp? = withContext(ioDispatcher) {
        lockedAppDao.getByPackageName(packageName)?.toDomain()
    }
}

internal suspend fun awaitExpiry(end: Long, now: () -> Long) {
    while (true) {
        val remaining = end - now()
        if (remaining <= 0) return
        // Android delays pause during deep sleep. Recheck wall time on long waits.
        delay(remaining.coerceAtMost(15_000L))
    }
}
