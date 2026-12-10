package com.blindnavai.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.blindnavai.app.accessibility.HapticIntensity
import com.blindnavai.app.accessibility.HapticPattern
import com.blindnavai.app.audio.SpeechPriority
import com.blindnavai.app.audio.TtsLanguageStatus
import com.blindnavai.app.audio.TtsVoiceLocaleOption
import com.blindnavai.app.camera.AvailableCameraOption
import com.blindnavai.app.data.local.TextSizePreference
import com.blindnavai.app.data.local.UserPreferences
import com.blindnavai.app.navigation.HapticTriggerMode
import com.blindnavai.app.utilities.AppContainer
import com.blindnavai.app.utilities.TempStorageCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(
    private val container: AppContainer
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = container.repository.userPreferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val ttsLanguageStatus: StateFlow<TtsLanguageStatus> = container.ttsManager.languageStatus
    val availableTtsLocales: StateFlow<List<TtsVoiceLocaleOption>> =
        container.ttsManager.availableLocales
    val availableCameras: StateFlow<List<AvailableCameraOption>> =
        container.sharedCameraManager.availableCameras

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun refreshTtsVoices() {
        container.ttsManager.refreshVoiceStatus()
    }

    fun refreshAvailableCameras() {
        container.sharedCameraManager.refreshAvailableCameras()
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch {
            container.repository.updateSpeechRate(rate)
        }
    }

    fun setTtsLanguageTag(languageTag: String, displayName: String) {
        viewModelScope.launch {
            container.repository.updateTtsLanguageTag(languageTag)
            container.ttsManager.speak(
                "Text to speech language set to $displayName.",
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun setTextSizePreference(preference: TextSizePreference) {
        viewModelScope.launch {
            container.repository.updateTextSizePreference(preference)
            container.ttsManager.speak(
                "Text size set to ${preference.displayName}.",
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun clearAllLocalData(context: Context, onCleared: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                container.repository.clearAllLocalData()
                TempStorageCleaner.clearTemporaryCaches(context.applicationContext)
            }
            container.hapticFeedbackManager.vibrate(HapticPattern.CONFIRMATION)
            val msg = "All local reading history, saved destinations, obstacle logs, emergency contacts, settings, and temporary image caches were deleted."
            _statusMessage.value = msg
            container.ttsManager.speak(msg, SpeechPriority.SYSTEM, forceInterrupt = true)
            onCleared()
        }
    }

    fun testSpeechSettings() {
        container.ttsManager.speak(
            "This is a sample of your current speech speed and pitch.",
            SpeechPriority.SYSTEM,
            forceInterrupt = true
        )
    }

    fun setSpeechPitch(pitch: Float) {
        viewModelScope.launch {
            container.repository.updateSpeechPitch(pitch)
        }
    }

    fun setObstacleThreshold(threshold: Float) {
        viewModelScope.launch {
            container.repository.updateObstacleConfidenceThreshold(threshold)
        }
    }

    fun setUseHardwareAcceleration(enabled: Boolean) {
        viewModelScope.launch {
            container.repository.updateUseHardwareAcceleration(enabled)
            container.ttsManager.speak(
                if (enabled) {
                    "Optional GPU acceleration enabled when supported, with CPU fallback."
                } else {
                    "CPU inference selected."
                },
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun setHapticEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.repository.updateHapticFeedbackEnabled(enabled)
            container.ttsManager.speak(
                if (enabled) "Haptic vibration enabled." else "Haptic vibration disabled.",
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun setHapticIntensity(intensity: HapticIntensity) {
        viewModelScope.launch {
            container.repository.updateHapticIntensity(intensity)
            container.ttsManager.speak(
                "Vibration intensity set to ${intensity.displayName}.",
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun setHapticTriggerMode(mode: HapticTriggerMode) {
        viewModelScope.launch {
            container.repository.updateHapticTriggerMode(mode)
        }
    }

    fun setAutoAnnounce(enabled: Boolean) {
        viewModelScope.launch {
            container.repository.updateAutoAnnounceObstacles(enabled)
            container.ttsManager.speak(
                if (enabled) "Automatic obstacle announcements enabled." else "Automatic obstacle announcements disabled.",
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun setAutoReadScannedText(enabled: Boolean) {
        viewModelScope.launch {
            container.repository.updateAutoReadScannedText(enabled)
            container.ttsManager.speak(
                if (enabled) "Automatic reading after text scan enabled." else "Automatic reading after text scan disabled.",
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun setMirrorCameraPreview(enabled: Boolean) {
        viewModelScope.launch { container.preferencesRepository.updateMirrorCameraPreview(enabled) }
    }

    fun setPreferredCameraIndex(index: Int, label: String) {
        viewModelScope.launch {
            container.repository.updatePreferredCameraIndex(index)
            container.ttsManager.speak(
                "Preferred camera set to $label.",
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun setHighContrastDark(enabled: Boolean) {
        viewModelScope.launch {
            container.repository.updateHighContrastMode(enabled)
        }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.repository.updateWakeWordEnabled(enabled)
            container.ttsManager.speak(
                if (enabled) {
                    "Foreground Hey BlindNav wake word enabled."
                } else {
                    "Wake word disabled."
                },
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun setAnnounceCooldownMs(ms: Long) {
        viewModelScope.launch {
            container.repository.updateAnnounceCooldownMs(ms)
        }
    }

    fun saveEmergencyContact(name: String, number: String) {
        viewModelScope.launch {
            container.repository.updateEmergencyContact(name, number)
            container.ttsManager.speak(
                "Emergency contact saved locally.",
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun resetOnboarding(onResetComplete: () -> Unit) {
        viewModelScope.launch {
            container.repository.resetOnboarding()
            onResetComplete()
        }
    }
}
