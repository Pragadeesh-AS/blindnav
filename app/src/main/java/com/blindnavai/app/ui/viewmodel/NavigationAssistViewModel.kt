package com.blindnavai.app.ui.viewmodel

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.blindnavai.app.audio.AssistiveAudioCategory
import com.blindnavai.app.camera.CameraMode
import com.blindnavai.app.camera.CameraSessionStatus
import com.blindnavai.app.camera.SharedCameraManager
import com.blindnavai.app.location.RoutePreviewState
import com.blindnavai.app.ml.DepthPreviewController
import com.blindnavai.app.ml.DetectedObstacle
import com.blindnavai.app.ml.DetectorDelegate
import com.blindnavai.app.ml.DetectorStatus
import com.blindnavai.app.ml.FrameQualityAnalyzer
import com.blindnavai.app.ml.FrameQualityStatus
import com.blindnavai.app.ml.FrameRateCalculator
import com.blindnavai.app.navigation.CameraHealthState
import com.blindnavai.app.navigation.HapticTriggerMode
import com.blindnavai.app.navigation.NavigationEngineConfig
import com.blindnavai.app.navigation.ObstacleAwarenessEngine
import com.blindnavai.app.utilities.AppContainer
import com.blindnavai.app.utilities.CooldownTracker
import com.blindnavai.app.utilities.SafetyConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class NavigationUiState(
    val isScanningActive: Boolean = true,
    val isMuted: Boolean = false,
    val obstacles: List<DetectedObstacle> = emptyList(),
    val primaryAlertText: String = "Point the camera ahead. Monocular detection cannot determine exact distance.",
    val lastAnnouncementText: String = "",
    val cameraHealth: CameraHealthState = CameraHealthState.OK,
    val inferenceTimeMs: Long = 0L,
    val processedFps: Float = 0f,
    val lastFrameTimestampMs: Long = 0L,
    val sourceImageWidth: Int = 0,
    val sourceImageHeight: Int = 0,
    val activeDelegate: DetectorDelegate = DetectorDelegate.CPU,
    val confidenceThreshold: Float = SafetyConstants.DEFAULT_OBSTACLE_CONFIDENCE,
    val isPredictionStale: Boolean = false,
    val errorMessage: String? = null
)

/**
 * MVVM ViewModel for Live Object Detection, delegating detection processing to
 * [ObstacleAwarenessEngine] and speech arbitration to [AudioPriorityManager].
 * Logically independent from map/route safety assertions.
 */
class NavigationAssistViewModel(
    private val container: AppContainer
) : ViewModel() {

    val spokenCaption = container.ttsManager.spokenCaption

    companion object {
        const val CAMERA_OWNER_ID = "navigation_assistant"
        private const val STALE_FRAME_THRESHOLD_MS = ObstacleAwarenessEngine.STALE_PREDICTION_THRESHOLD_MS
    }

    val sharedCameraManager: SharedCameraManager = container.sharedCameraManager
    val cameraStatus: StateFlow<CameraSessionStatus> = sharedCameraManager.sessionStatus
    val detectorStatus: StateFlow<DetectorStatus> = container.obstacleDetector.status

    val activeRoutePreview: StateFlow<RoutePreviewState?> =
        container.navigationSessionManager.sessionState
            .map { it.activeRoutePreview }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val obstacleEngine = container.obstacleAwarenessEngine
    private val audioPriorityManager = container.audioPriorityManager
    private val frameRateCalculator = FrameRateCalculator()
    private val logCooldownTracker = CooldownTracker()

    private val _uiState = MutableStateFlow(
        NavigationUiState(isMuted = audioPriorityManager.isNavigationMuted.value)
    )
    val uiState: StateFlow<NavigationUiState> = _uiState.asStateFlow()
    private val depthPreview = DepthPreviewController(container.appContext, viewModelScope)
    internal val depthPreviewState = depthPreview.state

    @Volatile
    private var engineConfig = NavigationEngineConfig()

    @Volatile
    private var preferHardwareAcceleration = false

    @Volatile
    private var lastFrameReceivedUptimeMs: Long = 0L

    init {
        obstacleEngine.setMuted(audioPriorityManager.isNavigationMuted.value)

        viewModelScope.launch {
            container.repository.userPreferences.collect { prefs ->
                preferHardwareAcceleration = prefs.useHardwareAcceleration
                engineConfig = NavigationEngineConfig(
                    minConfidenceThreshold = prefs.obstacleConfidenceThreshold,
                    perObjectCooldownMs = prefs.announceCooldownMs,
                    autoAnnounce = prefs.autoAnnounceObstacles,
                    hapticTriggerMode = if (prefs.hapticFeedbackEnabled) {
                        prefs.hapticTriggerMode
                    } else {
                        HapticTriggerMode.OFF
                    }
                )
                _uiState.update { it.copy(confidenceThreshold = prefs.obstacleConfidenceThreshold) }
            }
        }

        viewModelScope.launch {
            audioPriorityManager.isNavigationMuted.collect { muted ->
                obstacleEngine.setMuted(muted)
                _uiState.update { it.copy(isMuted = muted) }
            }
        }

        viewModelScope.launch {
            cameraStatus.collect { status ->
                if ((status as? CameraSessionStatus.Active)?.mode != CameraMode.NAVIGATION_ANALYSIS) {
                    obstacleEngine.clearRangeReference()
                    depthPreview.clearFrame()
                }
                when (status) {
                    is CameraSessionStatus.Active -> {
                        lastFrameReceivedUptimeMs = SystemClock.uptimeMillis()
                        _uiState.update {
                            it.copy(
                                cameraHealth = CameraHealthState.OK,
                                isPredictionStale = false,
                                errorMessage = null
                            )
                        }
                    }

                    is CameraSessionStatus.Unavailable,
                    is CameraSessionStatus.Error -> {
                        val announcement = obstacleEngine.onCameraUnavailable(
                            timestampMs = SystemClock.uptimeMillis()
                        )
                        val detail = when (status) {
                            is CameraSessionStatus.Unavailable -> status.reason
                            is CameraSessionStatus.Error -> status.message
                            else -> "Camera view unavailable."
                        }
                        _uiState.update {
                            it.copy(
                                cameraHealth = CameraHealthState.UNAVAILABLE,
                                obstacles = emptyList(),
                                primaryAlertText = "Camera view unavailable.",
                                errorMessage = detail
                            )
                        }
                        if (announcement != null) {
                            audioPriorityManager.speak(
                                text = announcement.text,
                                category = AssistiveAudioCategory.URGENT_NOTIFICATION,
                                forceInterrupt = true
                            )
                            announcement.hapticPattern?.let { container.hapticFeedbackManager.vibrate(it) }
                        }
                    }

                    else -> Unit
                }
            }
        }

        // Watchdog detecting stale/stalled camera input or stale ML predictions
        viewModelScope.launch {
            while (isActive) {
                delay(1500L)
                depthPreview.expireFrame()
                if (_uiState.value.isScanningActive &&
                    cameraStatus.value is CameraSessionStatus.Active
                ) {
                    val now = SystemClock.uptimeMillis()
                    val staleAlert = if (lastFrameReceivedUptimeMs > 0L &&
                        (now - lastFrameReceivedUptimeMs) > STALE_FRAME_THRESHOLD_MS
                    ) {
                        obstacleEngine.evaluateStaleness(now, STALE_FRAME_THRESHOLD_MS)
                    } else {
                        null
                    }
                    if (staleAlert != null) {
                        _uiState.update {
                            it.copy(
                                cameraHealth = CameraHealthState.STALE,
                                isPredictionStale = true,
                                primaryAlertText = "Camera predictions are stale. Check that the camera is active."
                            )
                        }
                        audioPriorityManager.speak(
                            text = staleAlert.text,
                            category = AssistiveAudioCategory.URGENT_NOTIFICATION,
                            forceInterrupt = true
                        )
                        staleAlert.hapticPattern?.let { container.hapticFeedbackManager.vibrate(it) }
                    }
                }
            }
        }
    }

    fun startNavigation() {
        if (_uiState.value.isScanningActive) return
        obstacleEngine.start()
        lastFrameReceivedUptimeMs = SystemClock.uptimeMillis()
        _uiState.update {
            it.copy(
                isScanningActive = true,
                isPredictionStale = false,
                primaryAlertText = "Object awareness started.",
                errorMessage = null
            )
        }
        audioPriorityManager.speak(
            text = "Object awareness started.",
            category = AssistiveAudioCategory.USER_CONTROL,
            forceInterrupt = true,
            bypassMute = true
        )
    }

    fun stopNavigation() {
        if (!_uiState.value.isScanningActive) return
        obstacleEngine.stop()
        frameRateCalculator.reset()
        _uiState.update {
            it.copy(
                isScanningActive = false,
                obstacles = emptyList(),
                processedFps = 0f,
                primaryAlertText = "Object awareness stopped."
            )
        }
        depthPreview.clearFrame()
        audioPriorityManager.stopAllAudio(spokenConfirmation = "Object awareness stopped.")
    }

    fun toggleScanning() {
        if (_uiState.value.isScanningActive) {
            stopNavigation()
        } else {
            startNavigation()
        }
    }

    fun toggleMute() {
        val nextMuted = !_uiState.value.isMuted
        audioPriorityManager.setNavigationMuted(nextMuted)
        obstacleEngine.setMuted(nextMuted)
        _uiState.update { it.copy(isMuted = nextMuted) }
        if (!nextMuted) {
            audioPriorityManager.speak(
                text = "Obstacle awareness audio resumed.",
                category = AssistiveAudioCategory.USER_CONTROL,
                forceInterrupt = true,
                bypassMute = true
            )
        }
    }

    fun repeatLastAnnouncement() {
        val last = obstacleEngine.getLastAnnouncementText()
            .ifBlank { container.ttsManager.lastSpokenText.value }
        if (last.isBlank()) {
            audioPriorityManager.speak(
                text = "No previous announcement to repeat.",
                category = AssistiveAudioCategory.ASSISTANT_RESPONSE,
                forceInterrupt = true,
                bypassMute = true
            )
            return
        }
        audioPriorityManager.speak(
            text = last,
            category = AssistiveAudioCategory.URGENT_NOTIFICATION,
            forceInterrupt = true,
            bypassMute = true
        )
    }

    fun toggleTorch(explicitEnabled: Boolean? = null) {
        val currentTorch = (cameraStatus.value as? CameraSessionStatus.Active)?.isTorchEnabled == true
        val target = explicitEnabled ?: !currentTorch
        sharedCameraManager.setTorchEnabled(CAMERA_OWNER_ID, target)
            .onSuccess { enabled ->
                audioPriorityManager.speak(
                    text = if (enabled) "Flashlight turned on." else "Flashlight turned off.",
                    category = AssistiveAudioCategory.USER_CONTROL,
                    forceInterrupt = true,
                    bypassMute = true
                )
            }
            .onFailure { error ->
                audioPriorityManager.speak(
                    text = error.message ?: "Flashlight unavailable.",
                    category = AssistiveAudioCategory.ASSISTANT_RESPONSE,
                    forceInterrupt = true,
                    bypassMute = true
                )
            }
    }

    fun canProcessNextFrame(): Boolean {
        return _uiState.value.isScanningActive && !container.obstacleDetector.isBusy()
    }

    fun calibrateRange() = speakMessage(obstacleEngine.calibrateRange(SystemClock.uptimeMillis()))

    fun toggleDepthPreview() = depthPreview.toggle()

    fun onFrameAvailable(bitmap: Bitmap) {
        if (!_uiState.value.isScanningActive) {
            bitmap.recycle()
            return
        }

        val frameTs = SystemClock.uptimeMillis()
        lastFrameReceivedUptimeMs = frameTs
        val frameQuality = FrameQualityAnalyzer.analyzeBitmap(bitmap)
        val activeCamera = cameraStatus.value as? CameraSessionStatus.Active
        if (frameQuality.status == FrameQualityStatus.OK &&
            activeCamera?.mode == CameraMode.NAVIGATION_ANALYSIS &&
            _uiState.value.isScanningActive
        ) {
            depthPreview.submit(bitmap, frameTs)
        } else {
            depthPreview.clearFrame()
        }

        container.obstacleDetector.detectLiveStreamAsync(
            bitmap = bitmap,
            frameTimestampMs = frameTs,
            scoreThreshold = engineConfig.minConfidenceThreshold,
            preferHardwareAcceleration = preferHardwareAcceleration
        ) { result ->
            if (!_uiState.value.isScanningActive) {
                return@detectLiveStreamAsync
            }
            result.onSuccess { analysis ->
                val completionMs = SystemClock.uptimeMillis()
                val fps = frameRateCalculator.recordFrameAndGetFps(completionMs)
                val decision = obstacleEngine.processDetections(
                    detections = analysis.obstacles,
                    frameQuality = frameQuality.status,
                    timestampMs = completionMs,
                    config = engineConfig
                )

                _uiState.update {
                    it.copy(
                        obstacles = decision.stableObstacles,
                        primaryAlertText = decision.statusText,
                        lastAnnouncementText = obstacleEngine.getLastAnnouncementText(),
                        cameraHealth = decision.cameraHealth,
                        inferenceTimeMs = analysis.inferenceTimeMs,
                        processedFps = fps,
                        lastFrameTimestampMs = analysis.timestampMs,
                        sourceImageWidth = analysis.imageWidth,
                        sourceImageHeight = analysis.imageHeight,
                        activeDelegate = analysis.delegateUsed,
                        isPredictionStale = false,
                        errorMessage = null
                    )
                }

                decision.hapticPattern?.let { pattern ->
                    container.hapticFeedbackManager.vibrate(pattern)
                }

                decision.announcementToSpeak?.let { announcement ->
                    val category = if (announcement.obstacle != null) {
                        AssistiveAudioCategory.URGENT_NOTIFICATION
                    } else {
                        AssistiveAudioCategory.ASSISTANT_RESPONSE
                    }
                    audioPriorityManager.speak(
                        text = announcement.text,
                        category = category,
                        forceInterrupt = category == AssistiveAudioCategory.URGENT_NOTIFICATION
                    )
                }

                decision.primaryObstacle?.let { primary ->
                    val logKey = "${primary.label.lowercase()}_${primary.zone.name}"
                    if (logCooldownTracker.shouldTrigger(logKey, keyCooldownMs = 5000L)) {
                        viewModelScope.launch(Dispatchers.IO) {
                            container.repository.logObstacle(
                                label = primary.label,
                                zone = primary.zone.name,
                                urgency = primary.urgency.name,
                                confidence = primary.confidence
                            )
                        }
                    }
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = error.message ?: "Obstacle detector failed.",
                        obstacles = emptyList()
                    )
                }
            }
        }
    }

    fun speakMessage(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
        audioPriorityManager.speak(
            text = message,
            category = AssistiveAudioCategory.ASSISTANT_RESPONSE,
            forceInterrupt = true,
            bypassMute = true
        )
    }

    override fun onCleared() {
        super.onCleared()
        sharedCameraManager.release(CAMERA_OWNER_ID)
        container.obstacleDetector.close()
        obstacleEngine.reset()
        frameRateCalculator.reset()
        container.ttsManager.resetCooldowns()
    }
}
