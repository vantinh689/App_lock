package com.kidguard.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kidguard.app.domain.model.IntruderLog

@Entity(
    tableName = "intruder_logs",
    indices = [Index(value = ["capturedAtEpochMillis"])]
)
data class IntruderLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val targetPackageName: String,
    val targetAppLabel: String,
    val encryptedPhotoPath: String,
    val failedAttemptsCount: Int,
    val capturedAtEpochMillis: Long
) {
    fun toDomain(): IntruderLog = IntruderLog(
        id = id,
        targetPackageName = targetPackageName,
        targetAppLabel = targetAppLabel,
        encryptedPhotoPath = encryptedPhotoPath,
        failedAttemptsCount = failedAttemptsCount,
        capturedAtEpochMillis = capturedAtEpochMillis
    )
}
