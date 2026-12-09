package com.kidguard.app.core.system.overlay

import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.function.Consumer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Monitors active screen recording sessions on Android 15+ (API 35, `VANILLA_ICE_CREAM`)
 * via [WindowManager.addScreenRecordingCallback] while the Lock Overlay is attached.
 *
 * Uses a dedicated [@RequiresApi] inner delegate so ART class verification on API 26–34
 * remains 100% safe.
 */
@Singleton
class ScreenRecordingMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val windowManager: WindowManager
) {
    private val _isRecordingDetected = MutableStateFlow(false)
    val isRecordingDetected: StateFlow<Boolean> = _isRecordingDetected.asStateFlow()

    private var activeCallbackRef: Any? = null

    fun startMonitoring() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            _isRecordingDetected.value = false
            return
        }
        if (activeCallbackRef != null) return

        runCatching {
            val registered = Api35ScreenRecordingDelegate.register(
                context = context,
                windowManager = windowManager,
                onRecordingStateChanged = { isVisible ->
                    _isRecordingDetected.value = isVisible
                }
            )
            activeCallbackRef = registered
        }.onFailure {
            _isRecordingDetected.value = false
        }
    }

    fun stopMonitoring() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val existing = activeCallbackRef
            activeCallbackRef = null
            if (existing != null) {
                runCatching {
                    Api35ScreenRecordingDelegate.unregister(windowManager, existing)
                }
            }
        }
        _isRecordingDetected.value = false
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private object Api35ScreenRecordingDelegate {
        fun register(
            context: Context,
            windowManager: WindowManager,
            onRecordingStateChanged: (Boolean) -> Unit
        ): Consumer<Int> {
            val callback = Consumer<Int> { state ->
                onRecordingStateChanged(state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE)
            }
            val initialState = windowManager.addScreenRecordingCallback(
                ContextCompat.getMainExecutor(context),
                callback
            )
            onRecordingStateChanged(initialState == WindowManager.SCREEN_RECORDING_STATE_VISIBLE)
            return callback
        }

        @Suppress("UNCHECKED_CAST")
        fun unregister(windowManager: WindowManager, token: Any) {
            val callback = token as? Consumer<Int> ?: return
            windowManager.removeScreenRecordingCallback(callback)
        }
    }
}
