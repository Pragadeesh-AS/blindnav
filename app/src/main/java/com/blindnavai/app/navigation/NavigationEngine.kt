package com.blindnavai.app.navigation

import com.blindnavai.app.accessibility.HapticPattern
import com.blindnavai.app.audio.SpeechPriority
import com.blindnavai.app.ml.DetectedObstacle
import com.blindnavai.app.ml.FrameQualityStatus
import com.blindnavai.app.ml.HazardUrgency
import com.blindnavai.app.ml.NormalizedBox
import com.blindnavai.app.ml.SpatialHazardAssessor
import com.blindnavai.app.ml.SpatialZone
import com.blindnavai.app.utilities.SafetyConstants

enum class CameraHealthState {
    OK,
    UNAVAILABLE,
    STALE,
    TOO_DARK,
    LOW_CONTRAST_OR_BLOCKED,
    BLURRY
}

enum class HapticTriggerMode {
    OFF,
    PROMINENT_ONLY,
    ALL_DETECTIONS
}

data class NavigationEngineConfig(
    val minConfidenceThreshold: Float = SafetyConstants.DEFAULT_OBSTACLE_CONFIDENCE,
    val minStableHits: Int = 2,
    val trackExpiryMs: Long = 1200L,
    val smoothingAlpha: Float = 0.55f,
    val perObjectCooldownMs: Long = SafetyConstants.DEFAULT_ANNOUNCE_COOLDOWN_MS,
    val globalCooldownMs: Long = 1100L,
    val identicalRepeatCooldownMs: Long = 6000L,
    val cameraHealthCooldownMs: Long = 6000L,
    val autoAnnounce: Boolean = true,
    val hapticTriggerMode: HapticTriggerMode = HapticTriggerMode.ALL_DETECTIONS
)

data class NavigationAnnouncement(
    val text: String,
    val priority: SpeechPriority,
    val hapticPattern: HapticPattern?,
    val obstacle: DetectedObstacle? = null
)

data class NavigationDecision(
    val isActive: Boolean,
    val isMuted: Boolean,
    val stableObstacles: List<DetectedObstacle>,
    val primaryObstacle: DetectedObstacle?,
    val statusText: String,
    val cameraHealth: CameraHealthState,
    val announcementToSpeak: NavigationAnnouncement?,
    val hapticPattern: HapticPattern?
)

/**
 * Intelligent obstacle awareness engine that transforms genuine ML object detections into
 * temporally smoothed, prioritized, non-repetitive spatial audio and haptic cues.
 *
 * Safety boundaries:
 * - Never claims a path is safe or clear when no object is detected.
 * - Never issues instructions to cross roads, step forward, or turn.
 * - Uses 2D bounding-box size strictly as an uncalibrated visual prominence heuristic, never
 *   as metric distance.
 */
class NavigationEngine {

    private data class TrackState(
        val key: String,
        val label: String,
        val smoothedConfidence: Float,
        val smoothedBox: NormalizedBox,
        val zone: SpatialZone,
        val hitCount: Int,
        val lastSeenMs: Long
    )

    // Pinhole scale reference: the same fully visible object at a measured one meter.
    // Keep it only while a single matching object stays in view.
    private var referenceHeight: Float? = null
    private var sample: DetectedObstacle? = null

    private fun estimateMetersFromPriorHeight(label: String, boxHeight: Float): Float {
        val safeHeight = boxHeight.coerceAtLeast(0.05f)
        val typicalMeters = when (label.lowercase()) {
            "person" -> 1.65f
            "bicycle", "motorcycle" -> 1.05f
            "car", "taxi" -> 1.50f
            "bus", "truck" -> 2.80f
            "chair", "dining table", "desk" -> 0.80f
            "couch", "sofa", "bed" -> 0.85f
            "dog" -> 0.55f
            "cat" -> 0.30f
            "backpack", "suitcase", "handbag" -> 0.50f
            "bottle", "cup" -> 0.22f
            "laptop", "tv", "monitor" -> 0.45f
            "potted plant" -> 0.65f
            "stop sign", "traffic light", "fire hydrant" -> 1.20f
            else -> 1.00f
        }
        return (typicalMeters / safeHeight).coerceIn(0.3f, 15.0f)
    }

    private fun buildGuidanceAction(zone: SpatialZone, meters: Float): String {
        return when (zone) {
            SpatialZone.CENTER -> "move left or right"
            SpatialZone.LEFT -> "move right"
            SpatialZone.RIGHT -> "move left"
        }
    }

    @Synchronized
    fun clearRangeReference() {
        referenceHeight = null
        sample = null
    }

    @Synchronized
    fun calibrateRange(nowMs: Long): String {
        val target = sample?.takeIf { nowMs - it.timestampMs in 0..1000 }
            ?: return "Keep one whole object in view at a measured one meter, then try again."
        referenceHeight = target.box.height
        return "Reference set for this ${target.label}. Keep the same object and angle in view."
    }

    private val tracks = mutableMapOf<String, TrackState>()
    private val lastObjectAnnouncementMs = mutableMapOf<String, Long>()
    private var lastGlobalAnnouncementMs: Long = 0L
    private var lastAnnouncementText: String = ""
    private var lastCameraHealthAlertMs: Long = 0L

    private var isRunning: Boolean = true
    private var isMuted: Boolean = false

    @Synchronized
    fun start() {
        isRunning = true
    }

    @Synchronized
    fun stop() {
        isRunning = false
        clearRangeReference()
        tracks.clear()
    }

    @Synchronized
    fun setMuted(muted: Boolean) {
        isMuted = muted
    }

    @Synchronized
    fun isRunning(): Boolean = isRunning

    @Synchronized
    fun isMuted(): Boolean = isMuted

    @Synchronized
    fun getLastAnnouncementText(): String = lastAnnouncementText

    @Synchronized
    fun reset() {
        clearRangeReference()
        tracks.clear()
        lastObjectAnnouncementMs.clear()
        lastGlobalAnnouncementMs = 0L
        lastCameraHealthAlertMs = 0L
        lastAnnouncementText = ""
    }

    @Synchronized
    fun processDetections(
        detections: List<DetectedObstacle>,
        frameQuality: FrameQualityStatus,
        timestampMs: Long,
        config: NavigationEngineConfig = NavigationEngineConfig()
    ): NavigationDecision {
        if (!isRunning) {
            return NavigationDecision(
                isActive = false,
                isMuted = isMuted,
                stableObstacles = emptyList(),
                primaryObstacle = null,
                statusText = "Navigation assistant stopped.",
                cameraHealth = CameraHealthState.OK,
                announcementToSpeak = null,
                hapticPattern = null
            )
        }

        expireStaleTracks(timestampMs, config.trackExpiryMs)

        // 1. Confidence filtering
        val filtered = detections.filter { it.confidence >= config.minConfidenceThreshold }

        val target = filtered.singleOrNull()?.takeIf {
            frameQuality == FrameQualityStatus.OK && it.box.top > 0.02f && it.box.bottom < 0.98f &&
                it.box.left > 0.02f && it.box.right < 0.98f && it.box.height > 0.04f
        }
        val previousSample = sample
        if (target == null || previousSample == null || target.label != previousSample.label ||
            timestampMs - previousSample.timestampMs > 1000 ||
            target.box.left >= previousSample.box.right || target.box.right <= previousSample.box.left ||
            target.box.top >= previousSample.box.bottom || target.box.bottom <= previousSample.box.top
        ) referenceHeight = null
        sample = target?.copy(timestampMs = timestampMs)

        // 2. Temporal smoothing across consecutive/recent frames
        val seenKeysThisFrame = mutableSetOf<String>()
        for (det in filtered) {
            val zone = SpatialHazardAssessor.classifyZone(det.box.centerX)
            val key = "${det.label.lowercase()}_${zone.name}"
            seenKeysThisFrame.add(key)

            val previous = tracks[key]
            val alpha = config.smoothingAlpha.coerceIn(0.1f, 1f)
            if (previous == null) {
                tracks[key] = TrackState(
                    key = key,
                    label = det.label,
                    smoothedConfidence = det.confidence,
                    smoothedBox = det.box,
                    zone = zone,
                    hitCount = 1,
                    lastSeenMs = timestampMs
                )
            } else {
                val blendedBox = NormalizedBox(
                    left = blend(previous.smoothedBox.left, det.box.left, alpha),
                    top = blend(previous.smoothedBox.top, det.box.top, alpha),
                    right = blend(previous.smoothedBox.right, det.box.right, alpha),
                    bottom = blend(previous.smoothedBox.bottom, det.box.bottom, alpha)
                )
                val updatedZone = SpatialHazardAssessor.classifyZone(blendedBox.centerX)
                tracks[key] = TrackState(
                    key = key,
                    label = det.label,
                    smoothedConfidence = blend(previous.smoothedConfidence, det.confidence, alpha),
                    smoothedBox = blendedBox,
                    zone = updatedZone,
                    hitCount = previous.hitCount + 1,
                    lastSeenMs = timestampMs
                )
            }
        }

        // Tracks not observed in this frame decay if they had only 1 hit (prevents stale flicker)
        val iterator = tracks.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in seenKeysThisFrame && entry.value.hitCount < config.minStableHits) {
                iterator.remove()
            }
        }

        // 3. Promote temporally stable detections & prioritize center + relevant + prominent
        val requiredHits = config.minStableHits.coerceAtLeast(1)
        val stableObstacles = tracks.values
            .filter { it.hitCount >= requiredHits && (timestampMs - it.lastSeenMs) <= config.trackExpiryMs }
            .map { track ->
                val prominence = SpatialHazardAssessor.classifyVisualProminence(track.smoothedBox, track.label)
                val reference = referenceHeight
                val estimatedMeters = if (reference != null && target != null && track.key in seenKeysThisFrame) {
                    (reference / target.box.height).coerceIn(0.3f, 15.0f)
                } else {
                    estimateMetersFromPriorHeight(track.label, track.smoothedBox.height)
                }
                val labelCap = track.label.replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase(java.util.Locale.US) else it.toString()
                }
                val action = buildGuidanceAction(track.zone, estimatedMeters)
                val spoken = "$labelCap, $action"
                DetectedObstacle(
                    label = track.label,
                    confidence = track.smoothedConfidence,
                    box = track.smoothedBox,
                    zone = track.zone,
                    urgency = prominence,
                    spokenAlert = spoken,
                    timestampMs = timestampMs,
                    stabilityHits = track.hitCount
                )
            }
            .sortedWith(
                compareBy<DetectedObstacle> { estimateMetersFromPriorHeight(it.label, it.box.height) }
                    .thenByDescending { it.zone == SpatialZone.CENTER }
                    .thenByDescending { it.confidence }
            )

        val primary = stableObstacles.firstOrNull()
        val cameraHealth = when (frameQuality) {
            FrameQualityStatus.OK -> CameraHealthState.OK
            FrameQualityStatus.TOO_DARK -> CameraHealthState.TOO_DARK
            FrameQualityStatus.LOW_CONTRAST_OR_BLOCKED -> CameraHealthState.LOW_CONTRAST_OR_BLOCKED
            FrameQualityStatus.BLURRY -> CameraHealthState.BLURRY
        }

        if (primary == null) {
            val healthPrompt = when (frameQuality) {
                FrameQualityStatus.TOO_DARK ->
                    "Wall or dark obstruction ahead, stop and check."
                FrameQualityStatus.LOW_CONTRAST_OR_BLOCKED ->
                    "Wall or obstruction ahead, stop and check."
                FrameQualityStatus.BLURRY ->
                    "Wall or blurry view ahead, stop and check."
                FrameQualityStatus.OK -> null
            }

            val announcement = if (!isMuted && config.autoAnnounce) {
                val prompt = healthPrompt ?: "No object detected."
                val cooldownMs = if (healthPrompt != null) config.cameraHealthCooldownMs else 4000L
                if (canEmitCameraHealthAlert(timestampMs, cooldownMs)) {
                    lastCameraHealthAlertMs = timestampMs
                    lastAnnouncementText = prompt
                    NavigationAnnouncement(
                        text = prompt,
                        priority = SpeechPriority.SYSTEM,
                        hapticPattern = null
                    )
                } else {
                    null
                }
            } else {
                null
            }

            val status = healthPrompt
                ?: "No recognized objects detected. Monocular camera cannot measure distance; continue using your white cane or guide dog."

            return NavigationDecision(
                isActive = true,
                isMuted = isMuted,
                stableObstacles = emptyList(),
                primaryObstacle = null,
                statusText = status,
                cameraHealth = cameraHealth,
                announcementToSpeak = announcement,
                hapticPattern = null
            )
        }

        // 4. Per-object cooldown + global anti-spam + identical repeat suppression:
        //    Select the highest-priority stable obstacle that is eligible to announce so a
        //    cooled-down object in one region does not silence a new object in another region.
        val announceCandidate = stableObstacles.firstOrNull { candidate ->
            val key = "${candidate.label.lowercase()}_${candidate.zone.name}"
            canAnnounceObject(
                objectKey = key,
                candidateText = candidate.spokenAlert,
                timestampMs = timestampMs,
                config = config
            )
        }

        val hapticPattern = if (announceCandidate != null) {
            determineHapticPattern(announceCandidate, config.hapticTriggerMode)
        } else {
            null
        }

        val announcement = if (announceCandidate != null) {
            val objectKey = "${announceCandidate.label.lowercase()}_${announceCandidate.zone.name}"
            lastObjectAnnouncementMs[objectKey] = timestampMs
            lastGlobalAnnouncementMs = timestampMs
            lastAnnouncementText = announceCandidate.spokenAlert
            if (!isMuted && config.autoAnnounce) {
                NavigationAnnouncement(
                    text = announceCandidate.spokenAlert,
                    priority = if (announceCandidate.zone == SpatialZone.CENTER &&
                        announceCandidate.urgency == HazardUrgency.IMMEDIATE
                    ) {
                        SpeechPriority.CRITICAL_SAFETY
                    } else {
                        SpeechPriority.NAVIGATION
                    },
                    hapticPattern = hapticPattern,
                    obstacle = announceCandidate
                )
            } else {
                null
            }
        } else {
            null
        }

        return NavigationDecision(
            isActive = true,
            isMuted = isMuted,
            stableObstacles = stableObstacles,
            primaryObstacle = primary,
            statusText = announceCandidate?.spokenAlert ?: primary.spokenAlert,
            cameraHealth = cameraHealth,
            announcementToSpeak = announcement,
            hapticPattern = hapticPattern
        )
    }

    @Synchronized
    fun onCameraUnavailable(
        timestampMs: Long,
        cooldownMs: Long = 6000L
    ): NavigationAnnouncement? {
        if (isMuted || !canEmitCameraHealthAlert(timestampMs, cooldownMs)) {
            return null
        }
        lastCameraHealthAlertMs = timestampMs
        val text = "Camera view unavailable."
        lastAnnouncementText = text
        return NavigationAnnouncement(
            text = text,
            priority = SpeechPriority.SYSTEM,
            hapticPattern = HapticPattern.ERROR
        )
    }

    @Synchronized
    fun onCameraStale(
        timestampMs: Long,
        cooldownMs: Long = 6000L
    ): NavigationAnnouncement? {
        if (!isRunning || isMuted || !canEmitCameraHealthAlert(timestampMs, cooldownMs)) {
            return null
        }
        lastCameraHealthAlertMs = timestampMs
        val text = "Camera input appears stalled. Check that the camera is active."
        lastAnnouncementText = text
        return NavigationAnnouncement(
            text = text,
            priority = SpeechPriority.SYSTEM,
            hapticPattern = HapticPattern.ERROR
        )
    }

    private fun expireStaleTracks(nowMs: Long, expiryMs: Long) {
        val iterator = tracks.entries.iterator()
        while (iterator.hasNext()) {
            if ((nowMs - iterator.next().value.lastSeenMs) > expiryMs) {
                iterator.remove()
            }
        }
    }

    private fun canAnnounceObject(
        objectKey: String,
        candidateText: String,
        timestampMs: Long,
        config: NavigationEngineConfig
    ): Boolean {
        if (lastGlobalAnnouncementMs > 0L &&
            (timestampMs - lastGlobalAnnouncementMs) < config.globalCooldownMs
        ) {
            return false
        }

        val lastForObject = lastObjectAnnouncementMs[objectKey]
        if (lastForObject != null &&
            (timestampMs - lastForObject) < config.perObjectCooldownMs
        ) {
            return false
        }

        if (candidateText == lastAnnouncementText &&
            lastGlobalAnnouncementMs > 0L &&
            (timestampMs - lastGlobalAnnouncementMs) < config.identicalRepeatCooldownMs
        ) {
            return false
        }

        return true
    }

    private fun canEmitCameraHealthAlert(nowMs: Long, cooldownMs: Long): Boolean {
        return lastCameraHealthAlertMs == 0L || (nowMs - lastCameraHealthAlertMs) >= cooldownMs
    }

    private fun determineHapticPattern(
        obstacle: DetectedObstacle,
        mode: HapticTriggerMode
    ): HapticPattern? {
        return when (mode) {
            HapticTriggerMode.OFF -> null
            HapticTriggerMode.PROMINENT_ONLY -> {
                if (obstacle.urgency == HazardUrgency.IMMEDIATE &&
                    obstacle.zone == SpatialZone.CENTER
                ) {
                    HapticPattern.IMMEDIATE_HAZARD
                } else {
                    null
                }
            }

            HapticTriggerMode.ALL_DETECTIONS -> {
                when {
                    obstacle.urgency == HazardUrgency.IMMEDIATE &&
                        obstacle.zone == SpatialZone.CENTER -> HapticPattern.IMMEDIATE_HAZARD
                    obstacle.urgency != HazardUrgency.FAR ||
                        obstacle.zone == SpatialZone.CENTER -> HapticPattern.NEAR_OBSTACLE
                    else -> HapticPattern.CONFIRMATION
                }
            }
        }
    }

    private fun blend(old: Float, new: Float, alpha: Float): Float =
        old * (1f - alpha) + new * alpha
}
