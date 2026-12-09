package com.kidguard.app.data.repository

import com.kidguard.app.data.local.db.LockedAppDao
import com.kidguard.app.data.local.db.LockedAppEntity
import com.kidguard.app.data.local.db.toEntity
import com.kidguard.app.di.IoDispatcher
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

    override suspend fun setAppLockState(
        packageName: String,
        appLabel: String,
        isLocked: Boolean,
        fakeCrashEnabled: Boolean,
        category: AppCategory
    ) = withContext(ioDispatcher) {
        val existing = lockedAppDao.getByPackageName(packageName)
        val entity = LockedAppEntity(
            packageName = packageName,
            appLabel = appLabel.ifBlank { existing?.appLabel ?: packageName },
            isLocked = isLocked,
            fakeCrashEnabled = existing?.fakeCrashEnabled ?: fakeCrashEnabled,
            categoryName = (existing?.categoryName ?: category.name),
            updatedAtEpochMillis = System.currentTimeMillis()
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
