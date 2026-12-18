package com.kidguard.app.data.repository

import com.kidguard.app.core.security.EncryptedMediaVault
import com.kidguard.app.data.local.db.IntruderLogDao
import com.kidguard.app.data.local.db.IntruderLogEntity
import com.kidguard.app.di.IoDispatcher
import com.kidguard.app.domain.model.IntruderLog
import com.kidguard.app.domain.repository.IntruderLogRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IntruderLogRepositoryImpl @Inject constructor(
    private val intruderLogDao: IntruderLogDao,
    private val encryptedMediaVault: EncryptedMediaVault,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : IntruderLogRepository {

    override val intruderLogsFlow: Flow<List<IntruderLog>> =
        intruderLogDao.observeAllLogs().map { list ->
            list.map(IntruderLogEntity::toDomain)
        }

    override val intruderCountFlow: Flow<Int> = intruderLogDao.observeLogCount()

    override suspend fun recordIntruderAttempt(
        targetPackageName: String,
        targetAppLabel: String,
        rawJpegBytes: ByteArray,
        failedAttemptsCount: Int
    ): Result<IntruderLog> = withContext(ioDispatcher) {
        try {
            val encryptedFile = encryptedMediaVault.encryptAndSavePhoto(
                rawJpegBytes = rawJpegBytes,
                associatedPackageName = targetPackageName
            )
            val now = System.currentTimeMillis()
            val entity = IntruderLogEntity(
                targetPackageName = targetPackageName,
                targetAppLabel = targetAppLabel,
                encryptedPhotoPath = encryptedFile.canonicalPath,
                failedAttemptsCount = failedAttemptsCount,
                capturedAtEpochMillis = now
            )
            val insertedId = intruderLogDao.insertLog(entity)
            Result.success(entity.copy(id = insertedId).toDomain())
        } catch (t: Throwable) {
            Arrays.fill(rawJpegBytes, 0.toByte())
            if (t is CancellationException) throw t
            Result.failure(t)
        }
    }

    override suspend fun decryptIntruderPhoto(log: IntruderLog): Result<ByteArray> =
        withContext(ioDispatcher) {
            try {
                Result.success(encryptedMediaVault.decryptPhoto(
                    encryptedFilePath = log.encryptedPhotoPath,
                    associatedPackageName = log.targetPackageName
                ))
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
            }
        }

    override suspend fun deleteIntruderLog(log: IntruderLog) = withContext(ioDispatcher) {
        encryptedMediaVault.deleteEncryptedPhoto(log.encryptedPhotoPath)
        intruderLogDao.deleteById(log.id)
    }

    override suspend fun clearAllIntruderLogs() = withContext(ioDispatcher) {
        encryptedMediaVault.clearVault()
        intruderLogDao.clearAll()
    }
}
