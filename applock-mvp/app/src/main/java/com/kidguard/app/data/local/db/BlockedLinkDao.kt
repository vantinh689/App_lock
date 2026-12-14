package com.kidguard.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BlockedLinkDao {

    @Query("SELECT * FROM blocked_links ORDER BY createdAtEpochMillis DESC")
    fun observeAllBlockedLinks(): Flow<List<BlockedLinkEntity>>

    @Query("SELECT pattern FROM blocked_links WHERE isEnabled = 1")
    fun observeEnabledPatterns(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLink(entity: BlockedLinkEntity): Long

    @Query("SELECT * FROM blocked_links WHERE pattern = :pattern LIMIT 1")
    suspend fun getByPattern(pattern: String): BlockedLinkEntity?

    @Query("UPDATE blocked_links SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM blocked_links WHERE id = :id")
    suspend fun deleteById(id: Long)
}
