package com.kidguard.app.domain.model

data class IntruderLog(
    val id: Long = 0L,
    val targetPackageName: String,
    val targetAppLabel: String,
    val encryptedPhotoPath: String,
    val failedAttemptsCount: Int,
    val capturedAtEpochMillis: Long
)
