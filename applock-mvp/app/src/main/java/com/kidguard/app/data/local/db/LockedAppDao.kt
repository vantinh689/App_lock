package com.kidguard.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LockedAppDao {

    @Query("SELECT * FROM locked_apps ORDER BY appLabel COLLATE NOCASE ASC")
    fun observeAllApps(): Flow<List<LockedAppEntity>>

    @Query("SELECT * FROM locked_apps WHERE isLocked = 1")
    fun observeActiveLockedApps(): Flow<List<LockedAppEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApp(entity: LockedAppEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApps(entities: List<LockedAppEntity>)

    @Query("UPDATE locked_apps SET fakeCrashEnabled = :enabled, updatedAtEpochMillis = :updatedAt WHERE packageName = :packageName")
    suspend fun updateFakeCrash(packageName: String, enabled: Boolean, updatedAt: Long)

    @Query("""
        UPDATE locked_apps SET isLocked = 0, lockUntilEpochMillis = NULL, updatedAtEpochMillis = :now
        WHERE isLocked = 1 AND lockUntilEpochMillis <= :now
    """)
    suspend fun expireLocks(now: Long)

    @Query("SELECT * FROM locked_apps WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackageName(packageName: String): LockedAppEntity?
}
