package com.kidguard.app.core.system.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.kidguard.app.di.ApplicationScope
import com.kidguard.app.di.IoDispatcher
import com.kidguard.app.di.MainDispatcher
import com.kidguard.app.domain.repository.IntruderLogRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.Arrays
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Silently captures a front-camera intruder photo in the background using CameraX
 * without attaching any Preview surface or writing temporary unencrypted files to disk.
 *
 * Captured bytes flow strictly in RAM:
 * `ImageProxy -> Upright JPEG ByteArray -> Keystore AES-256-GCM EncryptedMediaVault`.
 */
@Singleton
class IntruderSelfieManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val intruderLogRepository: IntruderLogRepository,
    @ApplicationScope private val appScope: CoroutineScope,
    @MainDispatcher private val mainDispatcher: CoroutineDispatcher,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val captureMutex = Mutex()
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun triggerSilentCaptureAsync(
        targetPackageName: String,
        targetAppLabel: String,
        failedAttemptsCount: Int
    ) {
        if (!hasCameraPermission()) return
        if (!captureMutex.tryLock()) return

        appScope.launch(ioDispatcher) {
            try {
                captureAndEncrypt(
                    targetPackageName = targetPackageName,
                    targetAppLabel = targetAppLabel,
                    failedAttemptsCount = failedAttemptsCount
                )
            } finally {
                captureMutex.unlock()
            }
        }
    }

    private suspend fun captureAndEncrypt(
        targetPackageName: String,
        targetAppLabel: String,
        failedAttemptsCount: Int
    ) {
        val cameraProvider = runCatching { awaitCameraProvider() }.getOrNull() ?: return
        val hasFrontCamera = runCatching {
            cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        }.getOrDefault(false)
        if (!hasFrontCamera) return

        var lifecycleOwner: EphemeralCameraLifecycleOwner? = null
        var imageCapture: ImageCapture? = null

        val jpegBytes: ByteArray? = try {
            withContext(mainDispatcher) {
                val owner = EphemeralCameraLifecycleOwner().also { it.start() }
                lifecycleOwner = owner

                val captureUseCase = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                    .setJpegQuality(82)
                    .build()
                imageCapture = captureUseCase

                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    owner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    captureUseCase
                )
            }

            // Brief sensor warm-up so front camera auto-exposure converges
            delay(SENSOR_AE_CONVERGENCE_MS)

            val activeCapture = imageCapture ?: return
            withTimeoutOrNull(CAPTURE_TIMEOUT_MS) {
                takeInMemoryJpeg(activeCapture)
            }
        } catch (_: Throwable) {
            null
        } finally {
            withContext(mainDispatcher) {
                runCatching { cameraProvider.unbindAll() }
                lifecycleOwner?.destroy()
            }
        }

        if (jpegBytes != null && jpegBytes.isNotEmpty()) {
            intruderLogRepository.recordIntruderAttempt(
                targetPackageName = targetPackageName,
                targetAppLabel = targetAppLabel,
                rawJpegBytes = jpegBytes,
                failedAttemptsCount = failedAttemptsCount
            )
        }
    }

    private suspend fun awaitCameraProvider(): ProcessCameraProvider =
        suspendCancellableCoroutine { continuation ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    try {
                        if (continuation.isActive) {
                            continuation.resume(future.get())
                        }
                    } catch (t: Throwable) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(t)
                        }
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        }

    private suspend fun takeInMemoryJpeg(imageCapture: ImageCapture): ByteArray? =
        suspendCancellableCoroutine { continuation ->
            imageCapture.takePicture(
                cameraExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val extracted = try {
                            extractNormalizedJpegBytes(image)
                        } catch (_: Throwable) {
                            null
                        } finally {
                            image.close()
                        }
                        if (continuation.isActive) {
                            continuation.resume(extracted)
                        } else if (extracted != null) {
                            Arrays.fill(extracted, 0.toByte())
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (continuation.isActive) {
                            continuation.resume(null)
                        }
                    }
                }
            )
        }

    private fun extractNormalizedJpegBytes(image: ImageProxy): ByteArray? {
        if (image.format != ImageFormat.JPEG || image.planes.isEmpty()) return null
        val buffer = image.planes[0].buffer
        val raw = ByteArray(buffer.remaining())
        buffer.get(raw)

        val rotation = image.imageInfo.rotationDegrees
        if (rotation == 0) {
            return raw
        }

        // Normalize rotation in memory so encrypted selfie renders upright in Intruder Gallery
        return try {
            val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return raw
            val matrix = Matrix().apply {
                postRotate(rotation.toFloat())
                // Mirror front-camera selfie horizontally for natural orientation
                postScale(-1f, 1f)
            }
            val transformed = Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.width,
                decoded.height,
                matrix,
                true
            )
            if (transformed !== decoded) {
                decoded.recycle()
            }
            val out = ByteArrayOutputStream()
            transformed.compress(Bitmap.CompressFormat.JPEG, 82, out)
            transformed.recycle()
            Arrays.fill(raw, 0.toByte())
            out.toByteArray()
        } catch (_: Throwable) {
            raw
        }
    }

    private class EphemeralCameraLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)

        override val lifecycle: Lifecycle
            get() = registry

        fun start() {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun destroy() {
            if (registry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            }
            if (registry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
        }
    }

    companion object {
        private const val SENSOR_AE_CONVERGENCE_MS = 180L
        private const val CAPTURE_TIMEOUT_MS = 4_500L
    }
}
