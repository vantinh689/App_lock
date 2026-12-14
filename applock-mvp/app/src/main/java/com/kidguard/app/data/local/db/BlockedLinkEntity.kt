package com.kidguard.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kidguard.app.domain.model.BlockedLink

@Entity(
    tableName = "blocked_links",
    indices = [Index(value = ["pattern"], unique = true)]
)
data class BlockedLinkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val pattern: String,
    val isEnabled: Boolean,
    val createdAtEpochMillis: Long
) {
    fun toDomain(): BlockedLink = BlockedLink(
        id = id,
        pattern = pattern,
        isEnabled = isEnabled,
        createdAtEpochMillis = createdAtEpochMillis
    )
}
