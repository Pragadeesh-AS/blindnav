package com.blindnavai.app.navigation

import com.blindnavai.app.ml.DetectedObstacle
import com.blindnavai.app.ml.FrameQualityStatus
import com.blindnavai.app.ml.HazardUrgency
import com.blindnavai.app.ml.NormalizedBox
import com.blindnavai.app.ml.SpatialZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationEngineTest {

    private fun detection(
        label: String,
        confidence: Float,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float
    ): DetectedObstacle {
        val box = NormalizedBox(left, top, right, bottom)
        val center = box.centerX
        val zone = when {
            center < 0.35f -> SpatialZone.LEFT
            center > 0.65f -> SpatialZone.RIGHT
            else -> SpatialZone.CENTER
        }
        return DetectedObstacle(
            label = label,
            confidence = confidence,
            box = box,
            zone = zone,
            urgency = HazardUrgency.NEAR,
            spokenAlert = ""
        )
    }

    @Test
    fun calibratedRangeUsesScaleAndClearsWhenTargetIsLost() {
        val engine = NavigationEngine()
        val config = NavigationEngineConfig(minStableHits = 1)
        val chair = detection("chair", 0.9f, 0.3f, 0.25f, 0.7f, 0.75f)
        engine.processDetections(listOf(chair), FrameQualityStatus.OK, 1000, config)
        engine.calibrateRange(1050)
        val smaller = chair.copy(box = NormalizedBox(0.4f, 0.375f, 0.6f, 0.625f))
        val next = engine.processDetections(listOf(smaller), FrameQualityStatus.OK, 1100, config)
        assertEquals("Chair, move left or right", next.statusText)
    }

    @Test
    fun confidenceFilteringAndTemporalSmoothing_rejectsSingleFrameFlickerAndPromotesStableDetections() {
        val engine = NavigationEngine()
        val config = NavigationEngineConfig(minConfidenceThreshold = 0.50f, minStableHits = 2)

        // Low-confidence detection (< 0.50) must be filtered out completely
        val lowConf = detection("chair", 0.35f, 0.4f, 0.4f, 0.6f, 0.7f)
        val d1 = engine.processDetections(listOf(lowConf), FrameQualityStatus.OK, 1000L, config)
        assertTrue(d1.stableObstacles.isEmpty())
        assertEquals("No object detected.", d1.announcementToSpeak?.text)

        // First frame of valid detection -> pending stability (not yet promoted)
        val personLeft = detection("person", 0.80f, 0.05f, 0.2f, 0.25f, 0.8f)
        val d2 = engine.processDetections(listOf(personLeft), FrameQualityStatus.OK, 1100L, config)
        assertTrue(d2.stableObstacles.isEmpty())

        // Second frame confirms stability -> promoted & announced in LEFT region
        val d3 = engine.processDetections(listOf(personLeft), FrameQualityStatus.OK, 1250L, config)
        assertEquals(1, d3.stableObstacles.size)
        assertEquals(SpatialZone.LEFT, d3.primaryObstacle?.zone)
        assertEquals("Person, move right", d3.announcementToSpeak?.text)
    }

    @Test
    fun prioritization_prefersCenterStableObjectOverSideObject() {
        val engine = NavigationEngine()
        val config = NavigationEngineConfig(minConfidenceThreshold = 0.50f, minStableHits = 2)

        val bicycleRight = detection("bicycle", 0.92f, 0.75f, 0.3f, 0.95f, 0.5f)
        val chairCenter = detection("chair", 0.74f, 0.40f, 0.45f, 0.60f, 0.75f)

        engine.processDetections(listOf(bicycleRight, chairCenter), FrameQualityStatus.OK, 1000L, config)
        val decision = engine.processDetections(
            listOf(bicycleRight, chairCenter),
            FrameQualityStatus.OK,
            1200L,
            config
        )

        assertEquals(2, decision.stableObstacles.size)
        assertEquals("chair", decision.primaryObstacle?.label)
        assertEquals(SpatialZone.CENTER, decision.primaryObstacle?.zone)
        assertEquals("Chair, move left or right", decision.announcementToSpeak?.text)
    }

    @Test
    fun cooldownBehavior_enforcesPerObjectCooldownAndIdenticalRepeatSuppression() {
        val engine = NavigationEngine()
        val config = NavigationEngineConfig(
            minConfidenceThreshold = 0.50f,
            minStableHits = 1,
            perObjectCooldownMs = 2500L,
            globalCooldownMs = 1000L,
            identicalRepeatCooldownMs = 6000L
        )

        val chairCenter = detection("chair", 0.80f, 0.40f, 0.45f, 0.60f, 0.75f)
        val bikeRight = detection("bicycle", 0.80f, 0.75f, 0.30f, 0.95f, 0.70f)

        // t=1000: chair ahead announces
        val r1 = engine.processDetections(listOf(chairCenter), FrameQualityStatus.OK, 1000L, config)
        assertEquals("Chair, move left or right", r1.announcementToSpeak?.text)

        // t=2000: inside chair's 2500ms per-object cooldown -> suppressed
        val r2 = engine.processDetections(listOf(chairCenter), FrameQualityStatus.OK, 2000L, config)
        assertNull(r2.announcementToSpeak)

        // t=3600: per-object cooldown (2500ms) expired, but identical repeat cooldown (6000ms) still active -> suppressed
        val r3 = engine.processDetections(listOf(chairCenter), FrameQualityStatus.OK, 3600L, config)
        assertNull(r3.announcementToSpeak)

        // t=3700: different object ("bicycle" on the right) is NOT blocked by chair's cooldown
        val r4 = engine.processDetections(listOf(bikeRight), FrameQualityStatus.OK, 3700L, config)
        assertEquals("Bicycle, move left", r4.announcementToSpeak?.text)

        // t=7200: after 6000ms identical repeat cooldown, chair ahead can announce again
        val r5 = engine.processDetections(listOf(chairCenter), FrameQualityStatus.OK, 7200L, config)
        assertEquals("Chair, move left or right", r5.announcementToSpeak?.text)
    }

    @Test
    fun safetyRules_emptyDetectionsNeverClaimClearOrSafePath() {
        val engine = NavigationEngine()
        val decision = engine.processDetections(
            detections = emptyList(),
            frameQuality = FrameQualityStatus.OK,
            timestampMs = 1000L
        )

        assertEquals("No object detected.", decision.announcementToSpeak?.text)
        assertFalse(decision.statusText.contains("clear", ignoreCase = true))
        assertFalse(decision.statusText.contains("safe", ignoreCase = true))
        assertTrue(decision.statusText.contains("distance", ignoreCase = true))
    }

    @Test
    fun controlsAndHealth_handlesMuteStopUnavailableAndDarkInput() {
        val engine = NavigationEngine()
        val config = NavigationEngineConfig(minStableHits = 1)
        val personLeft = detection("person", 0.85f, 0.05f, 0.2f, 0.25f, 0.8f)

        // Muted suppresses TTS output while preserving visual detections
        engine.setMuted(true)
        val mutedDecision = engine.processDetections(listOf(personLeft), FrameQualityStatus.OK, 1000L, config)
        assertEquals(1, mutedDecision.stableObstacles.size)
        assertNull(mutedDecision.announcementToSpeak)

        // Unmuted + camera unavailable announces honestly
        engine.setMuted(false)
        val unavailable = engine.onCameraUnavailable(timestampMs = 2000L)
        assertEquals("Camera view unavailable.", unavailable?.text)

        // Dark/covered camera input alerts user
        val darkDecision = engine.processDetections(emptyList(), FrameQualityStatus.TOO_DARK, 9000L, config)
        assertEquals(CameraHealthState.TOO_DARK, darkDecision.cameraHealth)
        assertNotNull(darkDecision.announcementToSpeak)

        // Stop deactivates processing
        engine.stop()
        val stopped = engine.processDetections(listOf(personLeft), FrameQualityStatus.OK, 10000L, config)
        assertFalse(stopped.isActive)
        assertTrue(stopped.stableObstacles.isEmpty())
    }
}
