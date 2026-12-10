package com.blindnavai.app.data.local

import com.blindnavai.app.accessibility.HapticIntensity
import com.blindnavai.app.navigation.HapticTriggerMode
import com.blindnavai.app.utilities.SafetyConstants

enum class TextSizePreference(val displayName: String, val scaleFactor: Float) {
    NORMAL("Normal", 1.0f),
    LARGE("Large", 1.15f),
    EXTRA_LARGE("Extra Large", 1.30f)
}

data class UserPreferences(
    val speechRate: Float = SafetyConstants.DEFAULT_SPEECH_RATE,
    val speechPitch: Float = SafetyConstants.DEFAULT_SPEECH_PITCH,
    val ttsLanguageTag: String = "",
    val obstacleConfidenceThreshold: Float = SafetyConstants.DEFAULT_OBSTACLE_CONFIDENCE,
    val useHardwareAcceleration: Boolean = false,
    val hapticFeedbackEnabled: Boolean = true,
    val hapticIntensity: HapticIntensity = HapticIntensity.MEDIUM,
    val hapticTriggerMode: HapticTriggerMode = HapticTriggerMode.ALL_DETECTIONS,
    val autoAnnounceObstacles: Boolean = true,
    val autoReadScannedText: Boolean = true,
    val mirrorCameraPreview: Boolean = false,
    val preferredCameraIndex: Int = -1,
    val highContrastMode: Boolean = false,
    val textSizePreference: TextSizePreference = TextSizePreference.NORMAL,
    val announceCooldownMs: Long = SafetyConstants.DEFAULT_ANNOUNCE_COOLDOWN_MS,
    val wakeWordEnabled: Boolean = true,
    val safetyDisclaimerAccepted: Boolean = false,
    val emergencyContactName: String = "",
    val emergencyContactNumber: String = ""
)
