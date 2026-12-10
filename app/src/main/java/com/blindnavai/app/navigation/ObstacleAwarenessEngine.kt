package com.blindnavai.app.navigation

import com.blindnavai.app.ml.DetectedObstacle
import com.blindnavai.app.ml.FrameQualityStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ObstacleAwarenessSnapshot(
    val isActive: Boolean = true,
    val isMuted: Boolean = false,
    val cameraHealth: CameraHealthState = CameraHealthState.OK,
    val obstacles: List<DetectedObstacle> = emptyList(),
    val primaryObstacle: DetectedObstacle? = null,
    val lastAnnouncementText: String = "",
    val lastPredictionTimestampMs: Long = 0L,
    val isPredictionStale: Boolean = false,
    val statusText: String = "Point the camera ahead. Monocular detection cannot determine exact distance."
)

/**
 * Logically independent real-time object awareness engine wrapping [NavigationEngine].
 *
 * Strict safety separation:
 * - Never reads map routes, polylines, GPS coordinates, or intersection geometry.
 * - Never infers road safety, crosswalk availability, or obstacle-free paths from ML detections
 *   or empty detection frames.
 */
class ObstacleAwarenessEngine(
    private val engine: NavigationEngine = NavigationEngine()
) {
    companion object {
        const val STALE_PREDICTION_THRESHOLD_MS = 4_000L
    }

    private val _snapshot = MutableStateFlow(ObstacleAwarenessSnapshot())
    val snapshot: StateFlow<ObstacleAwarenessSnapshot> = _snapshot.asStateFlow()

    @Synchronized
    fun start() {
        engine.start()
        _snapshot.value = _snapshot.value.copy(
            isActive = true,
            isPredictionStale = false,
            statusText = "Object detection active."
        )
    }

    @Synchronized
    fun stop() {
        engine.stop()
        _snapshot.value = _snapshot.value.copy(
            isActive = false,
            obstacles = emptyList(),
            primaryObstacle = null,
            isPredictionStale = false,
            statusText = "Object detection stopped."
        )
    }

    @Synchronized
    fun setMuted(muted: Boolean) {
        engine.setMuted(muted)
        _snapshot.value = _snapshot.value.copy(isMuted = muted)
    }

    @Synchronized
    fun reset() {
        engine.reset()
        _snapshot.value = ObstacleAwarenessSnapshot(
            isActive = engine.isRunning(),
            isMuted = engine.isMuted()
        )
    }

    fun clearRangeReference() = engine.clearRangeReference()

    fun calibrateRange(nowMs: Long) = engine.calibrateRange(nowMs)

    fun getLastAnnouncementText(): String = engine.getLastAnnouncementText()

    @Synchronized
    fun processDetections(
        detections: List<DetectedObstacle>,
        frameQuality: FrameQualityStatus,
        timestampMs: Long,
        config: NavigationEngineConfig = NavigationEngineConfig()
    ): NavigationDecision {
        val decision = engine.processDetections(
            detections = detections,
            frameQuality = frameQuality,
            timestampMs = timestampMs,
            config = config
        )
        _snapshot.value = ObstacleAwarenessSnapshot(
            isActive = decision.isActive,
            isMuted = decision.isMuted,
            cameraHealth = decision.cameraHealth,
            obstacles = decision.stableObstacles,
            primaryObstacle = decision.primaryObstacle,
            lastAnnouncementText = engine.getLastAnnouncementText(),
            lastPredictionTimestampMs = timestampMs,
            isPredictionStale = false,
            statusText = decision.statusText
        )
        return decision
    }

    @Synchronized
    fun onCameraUnavailable(timestampMs: Long): NavigationAnnouncement? {
        val alert = engine.onCameraUnavailable(timestampMs = timestampMs)
        _snapshot.value = _snapshot.value.copy(
            cameraHealth = CameraHealthState.UNAVAILABLE,
            obstacles = emptyList(),
            primaryObstacle = null,
            statusText = "Camera view unavailable."
        )
        return alert
    }

    @Synchronized
    fun evaluateStaleness(
        nowMs: Long,
        staleThresholdMs: Long = STALE_PREDICTION_THRESHOLD_MS
    ): NavigationAnnouncement? {
        val current = _snapshot.value
        if (!current.isActive || current.lastPredictionTimestampMs <= 0L) {
            return null
        }
        val elapsed = nowMs - current.lastPredictionTimestampMs
        if (elapsed <= staleThresholdMs) {
            return null
        }
        val staleAlert = engine.onCameraStale(timestampMs = nowMs)
        _snapshot.value = current.copy(
            cameraHealth = CameraHealthState.STALE,
            isPredictionStale = true,
            statusText = "Camera predictions are stale. Check camera view."
        )
        return staleAlert
    }

    /**
     * Generates an honest spoken summary for voice queries like "What can you see?".
     * Never infers clear paths or crossing safety when no objects are detected.
     */
    @Synchronized
    fun describeCurrentScene(
        nowMs: Long,
        staleThresholdMs: Long = STALE_PREDICTION_THRESHOLD_MS
    ): String {
        val state = _snapshot.value
        if (!state.isActive) {
            return "Object detection is currently stopped. Say Start obstacle detection to analyze camera input."
        }
        if (state.cameraHealth == CameraHealthState.UNAVAILABLE) {
            return "Camera is unavailable right now. Check camera permission or hardware status."
        }
        val isStale = state.isPredictionStale ||
            state.lastPredictionTimestampMs == 0L ||
            (nowMs - state.lastPredictionTimestampMs) > staleThresholdMs
        if (isStale) {
            return "No recent camera predictions are available yet, or the camera stream is stalled. Keep using your white cane or guide dog."
        }
        if (state.obstacles.isEmpty()) {
            return "No recognized objects are detected right now. This does not mean the path or crossing is clear or safe; continue using your white cane or guide dog."
        }

        val items = state.obstacles.take(3).joinToString("; ") { obstacle ->
            obstacle.spokenAlert.trimEnd('.')
        }
        return "In view: $items. Use your cane or guide dog to verify obstacles and crossings."
    }
}
