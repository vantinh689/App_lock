package com.kidguard.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.LockedApp

@Entity(
    tableName = "locked_apps",
    indices = [Index(value = ["isLocked"])]
)
data class LockedAppEntity(
    @PrimaryKey
    val packageName: String,
    val appLabel: String,
    val isLocked: Boolean,
    val fakeCrashEnabled: Boolean,
    val categoryName: String,
    val updatedAtEpochMillis: Long,
    val lockUntilEpochMillis: Long? = null
) {
    fun toDomain(): LockedApp = LockedApp(
        packageName = packageName,
        appLabel = appLabel,
        isLocked = isLocked,
        fakeCrashEnabled = fakeCrashEnabled,
        category = runCatching { AppCategory.valueOf(categoryName) }.getOrDefault(AppCategory.OTHER),
        updatedAtEpochMillis = updatedAtEpochMillis,
        lockUntilEpochMillis = lockUntilEpochMillis
    )
}

fun LockedApp.toEntity(): LockedAppEntity = LockedAppEntity(
    packageName = packageName,
    appLabel = appLabel,
    isLocked = isLocked,
    fakeCrashEnabled = fakeCrashEnabled,
    categoryName = category.name,
    updatedAtEpochMillis = updatedAtEpochMillis,
    lockUntilEpochMillis = lockUntilEpochMillis
)
