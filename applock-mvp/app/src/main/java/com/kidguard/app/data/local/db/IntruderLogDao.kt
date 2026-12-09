package com.kidguard.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface IntruderLogDao {

    @Query("SELECT * FROM intruder_logs ORDER BY capturedAtEpochMillis DESC")
    fun observeAllLogs(): Flow<List<IntruderLogEntity>>

    @Query("SELECT COUNT(*) FROM intruder_logs")
    fun observeLogCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(entity: IntruderLogEntity): Long

    @Query("DELETE FROM intruder_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM intruder_logs")
    suspend fun getAllLogs(): List<IntruderLogEntity>

    @Query("DELETE FROM intruder_logs")
    suspend fun clearAll()
}
