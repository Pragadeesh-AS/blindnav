package com.blindnavai.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.blindnavai.app.accessibility.HapticIntensity
import com.blindnavai.app.navigation.HapticTriggerMode
import com.blindnavai.app.utilities.SafetyConstants
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.blindNavDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "blindnav_preferences"
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SPEECH_PITCH = floatPreferencesKey("speech_pitch")
        val TTS_LANGUAGE_TAG = stringPreferencesKey("tts_language_tag")
        val OBSTACLE_THRESHOLD = floatPreferencesKey("obstacle_confidence_threshold")
        val USE_HARDWARE_ACCEL = booleanPreferencesKey("use_hardware_acceleration")
        val HAPTIC_ENABLED = booleanPreferencesKey("haptic_feedback_enabled")
        val HAPTIC_INTENSITY = stringPreferencesKey("haptic_intensity")
        val HAPTIC_TRIGGER_MODE = stringPreferencesKey("haptic_trigger_mode")
        val AUTO_ANNOUNCE = booleanPreferencesKey("auto_announce_obstacles")
        val AUTO_READ_SCANNED_TEXT = booleanPreferencesKey("auto_read_scanned_text")
        val MIRROR_CAMERA = booleanPreferencesKey("mirror_camera_preview")
        val PREFERRED_CAMERA_INDEX = intPreferencesKey("preferred_camera_index")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast_mode")
        val TEXT_SIZE_PREFERENCE = stringPreferencesKey("text_size_preference")
        val ANNOUNCE_COOLDOWN_MS = longPreferencesKey("announce_cooldown_ms")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val DISCLAIMER_ACCEPTED = booleanPreferencesKey("safety_disclaimer_accepted")
        val EMERGENCY_CONTACT_NAME = stringPreferencesKey("emergency_contact_name")
        val EMERGENCY_CONTACT_NUMBER = stringPreferencesKey("emergency_contact_number")
    }

    val preferencesFlow: Flow<UserPreferences> = context.blindNavDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            UserPreferences(
                speechRate = (prefs[Keys.SPEECH_RATE] ?: SafetyConstants.DEFAULT_SPEECH_RATE)
                    .coerceIn(SafetyConstants.MIN_SPEECH_RATE, SafetyConstants.MAX_SPEECH_RATE),
                speechPitch = (prefs[Keys.SPEECH_PITCH] ?: SafetyConstants.DEFAULT_SPEECH_PITCH)
                    .coerceIn(0.7f, 1.5f),
                ttsLanguageTag = prefs[Keys.TTS_LANGUAGE_TAG] ?: "",
                obstacleConfidenceThreshold = (prefs[Keys.OBSTACLE_THRESHOLD]
                    ?: SafetyConstants.DEFAULT_OBSTACLE_CONFIDENCE)
                    .coerceIn(0.25f, 0.85f),
                useHardwareAcceleration = prefs[Keys.USE_HARDWARE_ACCEL] ?: false,
                hapticFeedbackEnabled = prefs[Keys.HAPTIC_ENABLED] ?: true,
                hapticIntensity = runCatching {
                    HapticIntensity.valueOf(prefs[Keys.HAPTIC_INTENSITY] ?: HapticIntensity.MEDIUM.name)
                }.getOrDefault(HapticIntensity.MEDIUM),
                hapticTriggerMode = runCatching {
                    HapticTriggerMode.valueOf(prefs[Keys.HAPTIC_TRIGGER_MODE] ?: HapticTriggerMode.ALL_DETECTIONS.name)
                }.getOrDefault(HapticTriggerMode.ALL_DETECTIONS),
                autoAnnounceObstacles = prefs[Keys.AUTO_ANNOUNCE] ?: true,
                autoReadScannedText = prefs[Keys.AUTO_READ_SCANNED_TEXT] ?: true,
                mirrorCameraPreview = prefs[Keys.MIRROR_CAMERA] ?: false,
                preferredCameraIndex = prefs[Keys.PREFERRED_CAMERA_INDEX] ?: -1,
                highContrastMode = prefs[Keys.HIGH_CONTRAST] ?: false,
                textSizePreference = runCatching {
                    TextSizePreference.valueOf(
                        prefs[Keys.TEXT_SIZE_PREFERENCE] ?: TextSizePreference.NORMAL.name
                    )
                }.getOrDefault(TextSizePreference.NORMAL),
                announceCooldownMs = (prefs[Keys.ANNOUNCE_COOLDOWN_MS]
                    ?: SafetyConstants.DEFAULT_ANNOUNCE_COOLDOWN_MS)
                    .coerceIn(1000L, 6000L),
                wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: true,
                safetyDisclaimerAccepted = prefs[Keys.DISCLAIMER_ACCEPTED] ?: false,
                emergencyContactName = prefs[Keys.EMERGENCY_CONTACT_NAME] ?: "",
                emergencyContactNumber = prefs[Keys.EMERGENCY_CONTACT_NUMBER] ?: ""
            )
        }

    suspend fun updateSpeechRate(rate: Float) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.SPEECH_RATE] = rate.coerceIn(
                SafetyConstants.MIN_SPEECH_RATE,
                SafetyConstants.MAX_SPEECH_RATE
            )
        }
    }

    suspend fun updateSpeechPitch(pitch: Float) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.SPEECH_PITCH] = pitch.coerceIn(0.7f, 1.5f)
        }
    }

    suspend fun updateObstacleConfidenceThreshold(threshold: Float) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.OBSTACLE_THRESHOLD] = threshold.coerceIn(0.25f, 0.85f)
        }
    }

    suspend fun updateUseHardwareAcceleration(enabled: Boolean) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.USE_HARDWARE_ACCEL] = enabled
        }
    }

    suspend fun updateHapticFeedbackEnabled(enabled: Boolean) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.HAPTIC_ENABLED] = enabled
        }
    }

    suspend fun updateHapticIntensity(intensity: HapticIntensity) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.HAPTIC_INTENSITY] = intensity.name
        }
    }

    suspend fun updateHapticTriggerMode(mode: HapticTriggerMode) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.HAPTIC_TRIGGER_MODE] = mode.name
        }
    }

    suspend fun updateAutoAnnounceObstacles(enabled: Boolean) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.AUTO_ANNOUNCE] = enabled
        }
    }

    suspend fun updateAutoReadScannedText(enabled: Boolean) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.AUTO_READ_SCANNED_TEXT] = enabled
        }
    }

    suspend fun updateMirrorCameraPreview(enabled: Boolean) {
        context.blindNavDataStore.edit { it[Keys.MIRROR_CAMERA] = enabled }
    }

    suspend fun updatePreferredCameraIndex(index: Int) {
        context.blindNavDataStore.edit { it[Keys.PREFERRED_CAMERA_INDEX] = index }
    }

    suspend fun updateHighContrastMode(enabled: Boolean) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.HIGH_CONTRAST] = enabled
        }
    }

    suspend fun updateAnnounceCooldownMs(cooldownMs: Long) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.ANNOUNCE_COOLDOWN_MS] = cooldownMs.coerceIn(1000L, 6000L)
        }
    }

    suspend fun setSafetyDisclaimerAccepted(accepted: Boolean) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.DISCLAIMER_ACCEPTED] = accepted
        }
    }

    suspend fun updateEmergencyContact(name: String, number: String) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.EMERGENCY_CONTACT_NAME] = name.trim()
            prefs[Keys.EMERGENCY_CONTACT_NUMBER] = number.trim()
        }
    }

    suspend fun updateTtsLanguageTag(languageTag: String) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.TTS_LANGUAGE_TAG] = languageTag.trim()
        }
    }

    suspend fun updateTextSizePreference(preference: TextSizePreference) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.TEXT_SIZE_PREFERENCE] = preference.name
        }
    }

    suspend fun updateWakeWordEnabled(enabled: Boolean) {
        context.blindNavDataStore.edit { prefs ->
            prefs[Keys.WAKE_WORD_ENABLED] = enabled
        }
    }

    suspend fun clearAll() {
        context.blindNavDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}
