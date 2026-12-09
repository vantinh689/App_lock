package com.kidguard.app.ui.intruder

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kidguard.app.di.IoDispatcher
import com.kidguard.app.domain.model.IntruderLog
import com.kidguard.app.domain.repository.IntruderLogRepository
import com.kidguard.app.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Arrays
import javax.inject.Inject

data class IntruderGalleryUiState(
    val logs: List<IntruderLog> = emptyList(),
    val isIntruderCaptureEnabled: Boolean = false,
    val maxAttemptsThreshold: Int = 3
)

@HiltViewModel
class IntruderGalleryViewModel @Inject constructor(
    private val intruderLogRepository: IntruderLogRepository,
    settingsRepository: SettingsRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val decryptedBitmapCache = LruCache<Long, ImageBitmap>(20)

    val uiState: StateFlow<IntruderGalleryUiState> = combine(
        intruderLogRepository.intruderLogsFlow,
        settingsRepository.securityConfigFlow
    ) { logs, config ->
        IntruderGalleryUiState(
            logs = logs,
            isIntruderCaptureEnabled = config.intruderSelfieEnabled,
            maxAttemptsThreshold = config.intruderMaxAttempts
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = IntruderGalleryUiState()
    )

    suspend fun loadDecryptedPhoto(log: IntruderLog): ImageBitmap? {
        decryptedBitmapCache.get(log.id)?.let { return it }
        return withContext(ioDispatcher) {
            decryptedBitmapCache.get(log.id) ?: run {
                val plainBytes = intruderLogRepository.decryptIntruderPhoto(log).getOrNull()
                    ?: return@withContext null
                try {
                    val bitmap = BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size)
                    bitmap?.asImageBitmap()?.also { img ->
                        decryptedBitmapCache.put(log.id, img)
                    }
                } finally {
                    Arrays.fill(plainBytes, 0.toByte())
                }
            }
        }
    }

    fun deleteLog(log: IntruderLog) {
        viewModelScope.launch {
            decryptedBitmapCache.remove(log.id)
            intruderLogRepository.deleteIntruderLog(log)
        }
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            decryptedBitmapCache.evictAll()
            intruderLogRepository.clearAllIntruderLogs()
        }
    }

    override fun onCleared() {
        decryptedBitmapCache.evictAll()
        super.onCleared()
    }
}
