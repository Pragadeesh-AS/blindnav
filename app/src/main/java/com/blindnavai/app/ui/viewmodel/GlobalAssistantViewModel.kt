package com.blindnavai.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.blindnavai.app.audio.GlobalActionEvent
import com.blindnavai.app.audio.GlobalAssistantState
import com.blindnavai.app.audio.SpeechPriority
import com.blindnavai.app.audio.SpeechRecognitionCapability
import com.blindnavai.app.audio.TriggerSource
import com.blindnavai.app.audio.VoiceCommand
import com.blindnavai.app.audio.VoiceIntent
import com.blindnavai.app.audio.WakeWordState
import com.blindnavai.app.data.local.UserPreferences
import com.blindnavai.app.navigation.BlindNavRoute
import com.blindnavai.app.utilities.AppContainer
import com.blindnavai.app.utilities.SafetyConstants
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Shared application-wide ViewModel connecting every Compose screen to
 * [com.blindnavai.app.audio.GlobalVoiceAssistant].
 */
class GlobalAssistantViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val assistant = container.globalVoiceAssistant

    val preferences: StateFlow<UserPreferences?> = container.repository.userPreferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val assistantState: StateFlow<GlobalAssistantState> = assistant.state
    val speechCapability: StateFlow<SpeechRecognitionCapability> = assistant.speechCapability
    val wakeWordState: StateFlow<WakeWordState> = assistant.wakeWordState
    val wakeWordEnabled: StateFlow<Boolean> = assistant.wakeWordEnabled
    val isSpeaking: StateFlow<Boolean> = assistant.isSpeaking
    val globalEvents: SharedFlow<GlobalActionEvent> = assistant.globalEvents

    fun onAppForegrounded() {
        assistant.onAppForegrounded()
    }

    fun onAppBackgrounded() {
        assistant.onAppBackgrounded()
        container.locationCompassManager.stopCompass()
        container.locationCompassManager.stopLocationUpdates()
    }

    fun onMicrophoneButtonClicked() {
        assistant.startCommandListening(TriggerSource.MICROPHONE_BUTTON)
    }

    fun onPermissionResult(granted: Boolean) {
        assistant.onMicrophonePermissionResult(granted)
    }

    fun refreshHandsFreeListening() = assistant.refreshHandsFreeListening()

    fun stopListening() {
        assistant.stopListening()
    }

    fun stopSpeaking() {
        assistant.stopSpeaking()
    }

    fun cancelConversation() {
        assistant.cancelConversation()
    }

    fun confirmConversationPrompt() {
        assistant.respondToConversationPrompt(affirmative = true)
    }

    fun denyConversationPrompt() {
        assistant.respondToConversationPrompt(affirmative = false)
    }

    fun onRouteChanged(route: BlindNavRoute) {
        assistant.onRouteChanged(route)
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        assistant.setWakeWordEnabled(enabled)
    }

    fun speakScreenAnnouncement(text: String, priority: SpeechPriority = SpeechPriority.SYSTEM) {
        assistant.audioFeedbackManager.speak(text, priority, forceInterrupt = true)
    }

    fun readSafetyDisclaimerAloud() {
        assistant.audioFeedbackManager.speak(
            SafetyConstants.FULL_DISCLAIMER,
            SpeechPriority.SYSTEM,
            forceInterrupt = true
        )
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            container.repository.acceptSafetyDisclaimer()
            assistant.onOnboardingCompleted()
        }
    }

    fun executeCommandDirectly(command: VoiceCommand) {
        val mapped = when (command) {
            VoiceCommand.StartNavigation -> VoiceIntent.StartObstacleDetection
            VoiceCommand.StopNavigation -> VoiceIntent.StopObstacleDetection
            VoiceCommand.OpenReadingAssistant -> VoiceIntent.OpenReadingAssistant
            VoiceCommand.ScanText -> VoiceIntent.ScanAndReadText
            VoiceCommand.Repeat -> VoiceIntent.RepeatLastAnnouncement
            VoiceCommand.StopSpeaking -> VoiceIntent.StopSpeaking
            VoiceCommand.PauseReading -> VoiceIntent.PauseReading
            VoiceCommand.ResumeReading -> VoiceIntent.ResumeReading
            VoiceCommand.GoHome -> VoiceIntent.OpenScreen(BlindNavRoute.Home)
            VoiceCommand.OpenSettings -> VoiceIntent.OpenScreen(BlindNavRoute.Settings)
            is VoiceCommand.NavigateToDestination ->
                VoiceIntent.NavigateToDestination(command.destinationQuery)
            VoiceCommand.EmergencyAssistance -> VoiceIntent.OpenEmergency
            VoiceCommand.Help -> VoiceIntent.Help
            VoiceCommand.OpenVoiceAssistant -> VoiceIntent.OpenScreen(BlindNavRoute.Voice)
            VoiceCommand.OpenHistory -> VoiceIntent.OpenHistory
            VoiceCommand.MuteAudio -> VoiceIntent.MuteAlerts
            VoiceCommand.UnmuteAudio -> VoiceIntent.UnmuteAlerts
            VoiceCommand.ToggleFlashlight -> VoiceIntent.SetFlashlight(null)
            VoiceCommand.WhereAmI -> VoiceIntent.WhereAmI
            VoiceCommand.SaveCurrentPlace -> VoiceIntent.SaveCurrentPlace(null)
            is VoiceCommand.Unknown -> VoiceIntent.Unknown(command.transcript)
        }
        assistant.executeDirectIntent(mapped)
    }

    override fun onCleared() {
        super.onCleared()
        assistant.onAppBackgrounded()
    }
}
