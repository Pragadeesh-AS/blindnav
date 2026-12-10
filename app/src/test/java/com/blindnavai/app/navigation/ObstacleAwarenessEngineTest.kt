package com.blindnavai.app.navigation

import com.blindnavai.app.ml.DetectedObstacle
import com.blindnavai.app.ml.FrameQualityStatus
import com.blindnavai.app.ml.HazardUrgency
import com.blindnavai.app.ml.NormalizedBox
import com.blindnavai.app.ml.SpatialZone
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObstacleAwarenessEngineTest {

    @Test
    fun sceneDescriptionAndStaleDetection_reportHonestlyWithoutClaimingClearPath() {
        val engine = ObstacleAwarenessEngine()
        engine.start()

        val initialNoFrames = engine.describeCurrentScene(nowMs = 1000L)
        assertTrue(initialNoFrames.contains("white cane", ignoreCase = true))

        val person = DetectedObstacle(
            label = "person",
            confidence = 0.85f,
            box = NormalizedBox(0.35f, 0.2f, 0.65f, 0.85f),
            zone = SpatialZone.CENTER,
            urgency = HazardUrgency.IMMEDIATE,
            spokenAlert = ""
        )
        engine.processDetections(
            detections = listOf(person),
            frameQuality = FrameQualityStatus.OK,
            timestampMs = 2000L,
            config = NavigationEngineConfig(minStableHits = 1)
        )

        val activeScene = engine.describeCurrentScene(nowMs = 2500L)
        assertTrue(activeScene.contains("Person,"))
        assertFalse(activeScene.contains("safe crossing", ignoreCase = true))

        // After threshold with no new frames, staleness triggers and scene description discloses it
        val staleAnnouncement = engine.evaluateStaleness(nowMs = 7500L, staleThresholdMs = 4000L)
        assertNotNull(staleAnnouncement)
        assertTrue(engine.snapshot.value.isPredictionStale)

        val staleDescription = engine.describeCurrentScene(nowMs = 7500L, staleThresholdMs = 4000L)
        assertTrue(staleDescription.contains("stalled", ignoreCase = true))
    }
}
