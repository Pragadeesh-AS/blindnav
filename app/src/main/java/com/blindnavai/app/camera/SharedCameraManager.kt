package com.blindnavai.app.camera

import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.blindnavai.app.utilities.ImageUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Shared, lifecycle-aware CameraX manager used by both Navigation Assistant (Preview +
 * ImageAnalysis with STRATEGY_KEEP_ONLY_LATEST) and Reading Assistant (Preview +
 * ImageCapture in MAXIMIZE_QUALITY mode).
 */
class SharedCameraManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val coordinator = CameraSessionCoordinator()
    private val systemCameraManager: CameraManager? =
        appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    @Volatile
    private var lastProcessedFrameUptimeMs: Long = 0L

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var activeImageCapture: ImageCapture? = null
    private var pendingBindParams: PendingBindParams? = null
    private var availabilityCallback: CameraManager.AvailabilityCallback? = null

    private data class PendingBindParams(
        val ownerId: String,
        val mode: CameraMode,
        val lifecycleOwner: LifecycleOwner,
        val previewView: PreviewView,
        val requestedCameraIndex: Int,
        val minAnalysisIntervalMs: Long,
        val canProcessAnalysisFrame: (() -> Boolean)?,
        val onAnalysisFrame: ((Bitmap) -> Unit)?
    )

    private val _sessionStatus = MutableStateFlow<CameraSessionStatus>(CameraSessionStatus.Idle)
    val sessionStatus: StateFlow<CameraSessionStatus> = _sessionStatus.asStateFlow()

    private val _availableCameras = MutableStateFlow<List<AvailableCameraOption>>(emptyList())
    val availableCameras: StateFlow<List<AvailableCameraOption>> = _availableCameras.asStateFlow()

    fun refreshAvailableCameras() {
        val providerFuture = ProcessCameraProvider.getInstance(appContext)
        providerFuture.addListener(
            {
                runCatching {
                    val provider = providerFuture.get()
                    cameraProvider = provider
                    updateAvailableCameras(sortedCameras(provider))
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun sortedCameras(provider: ProcessCameraProvider): List<CameraInfo> =
        provider.availableCameraInfos.sortedBy {
            it.lensFacing != CameraSelector.LENS_FACING_BACK
        }

    private fun updateAvailableCameras(cameras: List<CameraInfo>) {
        val facingTotals = cameras.groupingBy { it.lensFacing }.eachCount()
        val facingSeen = mutableMapOf<Int, Int>()
        _availableCameras.value = cameras.mapIndexed { index, info ->
            val facing = info.lensFacing
            val baseName = when (facing) {
                CameraSelector.LENS_FACING_BACK -> "Rear Camera"
                CameraSelector.LENS_FACING_FRONT -> "Front Camera"
                else -> "External Camera"
            }
            val count = (facingSeen[facing] ?: 0) + 1
            facingSeen[facing] = count
            val label = if ((facingTotals[facing] ?: 0) > 1) "$baseName $count" else baseName
            AvailableCameraOption(
                index = index,
                lensFacing = facing,
                label = label
            )
        }
    }

    fun bindSession(
        ownerId: String,
        mode: CameraMode,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        requestedCameraIndex: Int = 0,
        minAnalysisIntervalMs: Long = 85L,
        canProcessAnalysisFrame: (() -> Boolean)? = null,
        onAnalysisFrame: ((Bitmap) -> Unit)? = null
    ) {
        pendingBindParams = PendingBindParams(
            ownerId = ownerId,
            mode = mode,
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            requestedCameraIndex = requestedCameraIndex,
            minAnalysisIntervalMs = minAnalysisIntervalMs,
            canProcessAnalysisFrame = canProcessAnalysisFrame,
            onAnalysisFrame = onAnalysisFrame
        )
        ensureAvailabilityCallbackRegistered()

        val token = coordinator.acquire(ownerId, mode)
        _sessionStatus.value = CameraSessionStatus.Initializing(mode)

        val providerFuture = ProcessCameraProvider.getInstance(appContext)
        providerFuture.addListener(
            {
                if (!coordinator.shouldAccept(ownerId, token)) {
                    return@addListener
                }

                runCatching {
                    val provider = providerFuture.get()
                    cameraProvider = provider

                    val cameras = sortedCameras(provider)
                    updateAvailableCameras(cameras)
                    if (cameras.isEmpty()) {
                        coordinator.releaseIfOwner(ownerId)
                        _sessionStatus.value = CameraSessionStatus.Unavailable(
                            "No camera detected. Waiting for a camera to become available..."
                        )
                        return@addListener
                    }

                    val startIndex = requestedCameraIndex.takeIf { it in cameras.indices } ?: 0
                    val candidateIndices = (startIndex until cameras.size) + (0 until startIndex)
                    val targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0

                    val analysisResolutionSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()

                    val previewResolutionSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .build()

                    var boundResult: Pair<Int, Camera>? = null
                    var lastError: Throwable? = null

                    // Automatically try each detected camera in order if the preferred one fails to open.
                    for (idx in candidateIndices) {
                        val candidate = cameras[idx]
                        val attempt = runCatching {
                            val preview = Preview.Builder()
                                .setResolutionSelector(previewResolutionSelector)
                                .setTargetRotation(targetRotation)
                                .build()
                                .also { it.surfaceProvider = previewView.surfaceProvider }

                            provider.unbindAll()
                            activeImageCapture = null
                            boundCamera = null

                            when (mode) {
                                CameraMode.NAVIGATION_ANALYSIS -> {
                                    val imageAnalysis = ImageAnalysis.Builder()
                                        .setResolutionSelector(analysisResolutionSelector)
                                        .setTargetRotation(targetRotation)
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                                        .build()
                                        .also { analysis ->
                                            analysis.setAnalyzer(cameraExecutor) { imageProxy: ImageProxy ->
                                                try {
                                                    val nowUptime = SystemClock.uptimeMillis()
                                                    val intervalReady = (nowUptime - lastProcessedFrameUptimeMs) >= minAnalysisIntervalMs
                                                    val consumerReady = canProcessAnalysisFrame?.invoke() ?: true
                                                    if (coordinator.shouldAccept(ownerId, token) &&
                                                        onAnalysisFrame != null &&
                                                        intervalReady &&
                                                        consumerReady
                                                    ) {
                                                        lastProcessedFrameUptimeMs = nowUptime
                                                        // 640px is 2x EfficientDet-Lite0's 320px input, saving memory & CPU
                                                        val bitmap = ImageUtils.imageProxyToUprightBitmap(
                                                            imageProxy = imageProxy,
                                                            maxDimensionPx = 640
                                                        )
                                                        onAnalysisFrame(bitmap)
                                                    }
                                                } catch (_: Throwable) {
                                                    // Prevent analyzer crash; ImageProxy is closed in finally.
                                                } finally {
                                                    imageProxy.close()
                                                }
                                            }
                                        }

                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        candidate.cameraSelector,
                                        preview,
                                        imageAnalysis
                                    )
                                }

                                CameraMode.READING_CAPTURE -> {
                                    val captureResolutionSelector = ResolutionSelector.Builder()
                                        .setAspectRatioStrategy(
                                            AspectRatioStrategy(
                                                AspectRatio.RATIO_4_3,
                                                AspectRatioStrategy.FALLBACK_RULE_AUTO
                                            )
                                        )
                                        .build()

                                    val imageCapture = ImageCapture.Builder()
                                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                                        .setResolutionSelector(captureResolutionSelector)
                                        .setTargetRotation(targetRotation)
                                        .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                                        .build()
                                    activeImageCapture = imageCapture

                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        candidate.cameraSelector,
                                        preview,
                                        imageCapture
                                    )
                                }
                            }
                        }

                        if (attempt.isSuccess) {
                            boundResult = idx to attempt.getOrThrow()
                            break
                        } else {
                            lastError = attempt.exceptionOrNull()
                        }
                    }

                    val (activeIndex, camera) = boundResult
                        ?: throw (lastError ?: IllegalStateException("No available camera could be initialized."))
                    val selected = cameras[activeIndex]

                    boundCamera = camera
                    val hasFlash = camera.cameraInfo.hasFlashUnit()
                    _sessionStatus.value = CameraSessionStatus.Active(
                        mode = mode,
                        cameraIndex = activeIndex,
                        cameraCount = cameras.size,
                        lensFacing = selected.lensFacing,
                        hasFlashUnit = hasFlash,
                        isTorchEnabled = false
                    )
                }.onFailure { error ->
                    if (coordinator.shouldAccept(ownerId, token)) {
                        coordinator.releaseIfOwner(ownerId)
                        _sessionStatus.value = CameraSessionStatus.Error(
                            error.message ?: "Failed to initialize camera."
                        )
                    }
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    fun captureHighQualityDocument(
        ownerId: String,
        onCaptured: (Bitmap) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        if (!coordinator.isActiveOwner(ownerId)) {
            onError(IllegalStateException("Camera session is not active for reading mode."))
            return
        }
        val imageCapture = activeImageCapture ?: run {
            onError(IllegalStateException("Document capture is not ready yet."))
            return
        }

        imageCapture.takePicture(
            cameraExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(imageProxy: ImageProxy) {
                    try {
                        val bitmap = ImageUtils.imageProxyToUprightBitmap(
                            imageProxy = imageProxy,
                            maxDimensionPx = 2048
                        )
                        onCaptured(bitmap)
                    } catch (t: Throwable) {
                        onError(t)
                    } finally {
                        imageProxy.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    onError(exception)
                }
            }
        )
    }

    fun setTorchEnabled(ownerId: String, enabled: Boolean): Result<Boolean> {
        if (!coordinator.isActiveOwner(ownerId)) {
            return Result.failure(IllegalStateException("Camera is not active."))
        }
        val camera = boundCamera
            ?: return Result.failure(IllegalStateException("Camera is not bound yet."))
        if (!camera.cameraInfo.hasFlashUnit()) {
            return Result.failure(UnsupportedOperationException("Flashlight is not available on this device."))
        }
        camera.cameraControl.enableTorch(enabled)
        val current = _sessionStatus.value
        if (current is CameraSessionStatus.Active) {
            _sessionStatus.value = current.copy(isTorchEnabled = enabled)
        }
        return Result.success(enabled)
    }

    fun hasFlashUnit(): Boolean = boundCamera?.cameraInfo?.hasFlashUnit() == true

    fun release(ownerId: String) {
        if (!coordinator.releaseIfOwner(ownerId)) {
            return
        }
        pendingBindParams = null
        unregisterAvailabilityCallback()
        unbindOnMainThread()
    }

    fun shutdown() {
        pendingBindParams = null
        unregisterAvailabilityCallback()
        coordinator.forceReleaseAll()
        unbindOnMainThread()
        cameraExecutor.shutdown()
    }

    private fun ensureAvailabilityCallbackRegistered() {
        if (availabilityCallback != null) return
        val manager = systemCameraManager ?: return
        val callback = object : CameraManager.AvailabilityCallback() {
            override fun onCameraAvailable(cameraId: String) {
                val params = pendingBindParams ?: return
                val status = _sessionStatus.value
                if (status is CameraSessionStatus.Unavailable || status is CameraSessionStatus.Error) {
                    bindSession(
                        ownerId = params.ownerId,
                        mode = params.mode,
                        lifecycleOwner = params.lifecycleOwner,
                        previewView = params.previewView,
                        requestedCameraIndex = params.requestedCameraIndex,
                        minAnalysisIntervalMs = params.minAnalysisIntervalMs,
                        canProcessAnalysisFrame = params.canProcessAnalysisFrame,
                        onAnalysisFrame = params.onAnalysisFrame
                    )
                }
            }
        }
        availabilityCallback = callback
        runCatching {
            manager.registerAvailabilityCallback(callback, mainHandler)
        }.onFailure {
            availabilityCallback = null
        }
    }

    private fun unregisterAvailabilityCallback() {
        val callback = availabilityCallback ?: return
        availabilityCallback = null
        runCatching {
            systemCameraManager?.unregisterAvailabilityCallback(callback)
        }
    }

    private fun unbindOnMainThread() {
        val cleanup = {
            runCatching {
                boundCamera?.cameraControl?.enableTorch(false)
            }
            runCatching {
                cameraProvider?.unbindAll()
            }
            boundCamera = null
            activeImageCapture = null
            _sessionStatus.value = CameraSessionStatus.Idle
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanup()
        } else {
            mainHandler.post(cleanup)
        }
    }
}
