package com.kidguard.app.domain.repository

import com.kidguard.app.domain.model.IntruderLog
import kotlinx.coroutines.flow.Flow

interface IntruderLogRepository {
    val intruderLogsFlow: Flow<List<IntruderLog>>
    val intruderCountFlow: Flow<Int>

    /**
     * Encrypts [rawJpegBytes] using Android Keystore AES-256-GCM into app-private internal storage
     * (`filesDir/intruder_vault`), records metadata in Room, and zeroizes [rawJpegBytes].
     */
    suspend fun recordIntruderAttempt(
        targetPackageName: String,
        targetAppLabel: String,
        rawJpegBytes: ByteArray,
        failedAttemptsCount: Int
    ): Result<IntruderLog>

    /**
     * Decrypts an encrypted intruder photo into memory on demand for the Intruder Gallery.
     */
    suspend fun decryptIntruderPhoto(log: IntruderLog): Result<ByteArray>

    suspend fun deleteIntruderLog(log: IntruderLog)

    suspend fun clearAllIntruderLogs()
}
