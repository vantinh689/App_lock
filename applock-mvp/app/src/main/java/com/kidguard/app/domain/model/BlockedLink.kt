package com.kidguard.app.domain.model

data class BlockedLink(
    val id: Long = 0L,
    val pattern: String,
    val isEnabled: Boolean = true,
    val createdAtEpochMillis: Long = System.currentTimeMillis()
)
