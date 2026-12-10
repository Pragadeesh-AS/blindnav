package com.blindnavai.app.audio

import android.content.Context
import com.blindnavai.app.data.repository.BlindNavRepository
import com.blindnavai.app.location.LocationCompassManager
import com.blindnavai.app.navigation.BlindNavRoute
import com.blindnavai.app.navigation.NavigationSessionManager
import com.blindnavai.app.utilities.PermissionHelper
import com.blindnavai.app.utilities.SafetyConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class TriggerSource {
    WAKE_WORD,
    MICROPHONE_BUTTON,
    FOLLOW_UP_PROMPT
}

sealed class GlobalAssistantState {
    data class Ready(
        val statusDetail: String,
        val wakeWordActive: Boolean,
        val promptBanner: String? = null
    ) : GlobalAssistantState()

    data class Listening(
        val source: TriggerSource,
        val promptHint: String? = null,
        val partialTranscript: String = ""
    ) : GlobalAssistantState()

    data class Processing(val transcript: String) : GlobalAssistantState()

    data class Speaking(
        val message: String,
        val promptBanner: String? = null
    ) : GlobalAssistantState()

    data class Error(
        val message: String,
        val promptBanner: String? = null
    ) : GlobalAssistantState()

    data class MicrophoneUnavailable(val reason: String) : GlobalAssistantState()
}

/**
 * Centralized voice-first coordinator integrating:
 * - Foreground "Hey BlindNav" WakeWordDetector (Vosk grammar spotting)
 * - Push-to-talk SpeechRecognitionManager (on-device preferred, online disclosed)
 * - Natural-language VoiceIntentParser & multi-turn ConversationStateManager
 * - VoiceCommandDispatcher connecting every app module cleanly
 * - AudioFeedbackManager (audio focus, earcon cues, haptics, TTS echo prevention)
 */
class GlobalVoiceAssistant(
    context: Context,
    private val repository: BlindNavRepository,
    val wakeWordDetector: WakeWordDetector,
    val speechRecognitionManager: SpeechRecognitionManager,
    val audioFeedbackManager: AudioFeedbackManager,
    val audioPriorityManager: AudioPriorityManager,
    val conversationStateManager: ConversationStateManager,
    locationCompassManager: LocationCompassManager,
    navigationSessionManager: NavigationSessionManager
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val dispatcher = VoiceCommandDispatcher(
        appContext = appContext,
        repository = repository,
        ttsManager = audioFeedbackManager.ttsManager,
        audioFeedbackManager = audioFeedbackManager,
        audioPriorityManager = audioPriorityManager,
        locationCompassManager = locationCompassManager,
        conversationStateManager = conversationStateManager,
        navigationSessionManager = navigationSessionManager
    )

    val globalEvents: SharedFlow<GlobalActionEvent> = dispatcher.events
    val speechCapability: StateFlow<SpeechRecognitionCapability> = speechRecognitionManager.capability
    val wakeWordState: StateFlow<WakeWordState> = wakeWordDetector.state
    val isSpeaking: StateFlow<Boolean> = audioFeedbackManager.ttsManager.isSpeaking

    private val _wakeWordEnabled = MutableStateFlow(true)
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _state = MutableStateFlow<GlobalAssistantState>(
        GlobalAssistantState.Ready(
            statusDetail = "Say \"Hey BlindNav\" or tap Speak.",
            wakeWordActive = false
        )
    )
    val state: StateFlow<GlobalAssistantState> = _state.asStateFlow()

    private var isForeground = false
    private var onboardingCompleted = false
    private var hasAnnouncedWelcome = false
    private var isCommandCaptureActive = false
    private var pendingFollowUpAfterSpeech = false
    private var followUpWatchJob: Job? = null
    private var wakeResumeJob: Job? = null

    init {
        scope.launch {
            repository.userPreferences.collect { prefs ->
                _wakeWordEnabled.value = prefs.wakeWordEnabled
                onboardingCompleted = prefs.safetyDisclaimerAccepted
                audioFeedbackManager.ttsManager.updateVoiceSettings(
                    rate = prefs.speechRate,
                    pitch = prefs.speechPitch,
                    languageTag = prefs.ttsLanguageTag
                )
                audioFeedbackManager.hapticFeedbackManager.isEnabled = prefs.hapticFeedbackEnabled
                audioFeedbackManager.hapticFeedbackManager.intensity = prefs.hapticIntensity
                syncWakeWordAndStartupGreeting()
            }
        }

        scope.launch {
            audioFeedbackManager.ttsManager.isReady.collect { ready ->
                if (ready) {
                    syncWakeWordAndStartupGreeting()
                }
            }
        }

        scope.launch {
            audioFeedbackManager.ttsManager.isSpeaking.collect { speakingNow ->
                if (speakingNow) {
                    wakeResumeJob?.cancel()
                    wakeWordDetector.pauseAndReleaseMicrophone(WakeWordState.PausedForSpeech)
                } else {
                    audioFeedbackManager.abandonAudioFocus()
                    if (!isCommandCaptureActive && !pendingFollowUpAfterSpeech) {
                        scheduleWakeWordResume()
                        if (_state.value is GlobalAssistantState.Speaking) {
                            refreshReadyState()
                        }
                    }
                }
            }
        }

        scope.launch {
            wakeWordDetector.detections.collect { detection ->
                if (isForeground && !isCommandCaptureActive && !audioFeedbackManager.ttsManager.isSpeaking.value) {
                    if (detection.phrase == "Hey BlindNav") {
                        onWakeWordDetected()
                    } else {
                        handleRecognizedHypotheses(listOf(detection.phrase))
                        scheduleWakeWordResume()
                    }
                }
            }
        }

        scope.launch {
            speechRecognitionManager.state.collect { recState ->
                when (recState) {
                    VoiceListeningState.PreparingMic,
                    VoiceListeningState.Listening -> Unit
                    is VoiceListeningState.Error -> {
                        isCommandCaptureActive = false
                        audioPriorityManager.releaseMicrophoneSession()
                        audioFeedbackManager.playErrorCue()
                        _state.value = GlobalAssistantState.Error(
                            message = recState.message,
                            promptBanner = conversationStateManager.currentPromptBanner()
                        )
                        speakAndUpdateState(
                            message = recState.message,
                            awaitFollowUp = false,
                            category = AssistiveAudioCategory.ASSISTANT_RESPONSE
                        )
                    }
                    else -> Unit
                }
            }
        }

        scope.launch {
            wakeWordDetector.state.collect {
                if (_state.value is GlobalAssistantState.Ready) {
                    refreshReadyState()
                }
            }
        }

        scope.launch {
            speechRecognitionManager.partialTranscript.collect { partial ->
                val current = _state.value
                if (current is GlobalAssistantState.Listening && partial.isNotBlank()) {
                    _state.value = current.copy(partialTranscript = partial)
                }
            }
        }
    }

    fun onAppForegrounded() {
        isForeground = true
        speechRecognitionManager.refreshCapability()
        syncWakeWordAndStartupGreeting()
        refreshReadyState()
    }

    fun onAppBackgrounded() {
        isForeground = false
        followUpWatchJob?.cancel()
        wakeResumeJob?.cancel()
        pendingFollowUpAfterSpeech = false
        isCommandCaptureActive = false
        wakeWordDetector.pauseAndReleaseMicrophone(WakeWordState.PausedBackground)
        speechRecognitionManager.cancelAndRelease()
        audioPriorityManager.releaseMicrophoneSession()
    }

    fun onOnboardingCompleted() {
        onboardingCompleted = true
        hasAnnouncedWelcome = true
        speakAndUpdateState(SafetyConstants.STARTUP_READY_ANNOUNCEMENT, awaitFollowUp = false)
    }

    fun onMicrophonePermissionResult(granted: Boolean) {
        if (granted) {
            startCommandListening(TriggerSource.MICROPHONE_BUTTON)
        } else {
            _state.value = GlobalAssistantState.MicrophoneUnavailable(
                "Microphone permission denied. All features remain available via touch and TalkBack buttons."
            )
            audioFeedbackManager.playErrorCue()
            speakAndUpdateState(
                "Microphone permission denied. Use the on-screen buttons instead.",
                awaitFollowUp = false
            )
        }
    }

    fun startCommandListening(source: TriggerSource = TriggerSource.MICROPHONE_BUTTON) {
        if (!PermissionHelper.hasAudioPermission(appContext)) {
            _state.value = GlobalAssistantState.MicrophoneUnavailable(
                "Microphone permission is required for voice commands."
            )
            return
        }
        val cap = speechRecognitionManager.refreshCapability()
        if (cap == SpeechRecognitionCapability.UNAVAILABLE) {
            val msg = "Speech recognition service is unavailable on this device."
            _state.value = GlobalAssistantState.MicrophoneUnavailable(msg)
            audioFeedbackManager.playErrorCue()
            speakAndUpdateState(msg, awaitFollowUp = false)
            return
        }

        followUpWatchJob?.cancel()
        wakeResumeJob?.cancel()
        pendingFollowUpAfterSpeech = false
        isCommandCaptureActive = true

        // Release wake-word AudioRecord & silence TTS before opening SpeechRecognizer
        wakeWordDetector.pauseAndReleaseMicrophone(WakeWordState.PausedForSpeech)
        val wasSpeaking = audioFeedbackManager.ttsManager.isSpeaking.value
        audioPriorityManager.acquireMicrophoneSession()
        speechRecognitionManager.markPreparingMic()

        if (source == TriggerSource.WAKE_WORD) {
            audioFeedbackManager.playWakeCue()
        } else {
            audioFeedbackManager.playListeningCue()
        }

        val hint = conversationStateManager.currentPromptBanner()
        _state.value = GlobalAssistantState.Listening(source = source, promptHint = hint)

        scope.launch {
            if (wasSpeaking || source == TriggerSource.WAKE_WORD) {
                delay(280L)
            }
            speechRecognitionManager.startConversationalCapture(
                onHypotheses = { matches ->
                    isCommandCaptureActive = false
                    audioPriorityManager.releaseMicrophoneSession()
                    handleRecognizedHypotheses(matches)
                },
                onSessionEnded = {
                    isCommandCaptureActive = false
                    audioPriorityManager.releaseMicrophoneSession()
                }
            )
        }
    }

    fun stopListening() {
        isCommandCaptureActive = false
        followUpWatchJob?.cancel()
        pendingFollowUpAfterSpeech = false
        speechRecognitionManager.stopListening()
        audioPriorityManager.releaseMicrophoneSession()
        refreshReadyState()
        scheduleWakeWordResume()
    }

    fun stopSpeaking() {
        pendingFollowUpAfterSpeech = false
        followUpWatchJob?.cancel()
        audioPriorityManager.stopAllAudio()
        refreshReadyState()
        scheduleWakeWordResume()
    }

    fun cancelConversation() {
        conversationStateManager.clearContext()
        pendingFollowUpAfterSpeech = false
        followUpWatchJob?.cancel()
        audioPriorityManager.stopAllAudio(spokenConfirmation = "Cancelled.")
        refreshReadyState()
        scheduleWakeWordResume()
    }

    fun respondToConversationPrompt(affirmative: Boolean) {
        val intent = if (affirmative) VoiceIntent.Affirmative else VoiceIntent.Negative
        scope.launch {
            val outcome = dispatcher.dispatch(intent)
            handleDispatchOutcome(outcome)
        }
    }

    fun executeDirectIntent(intent: VoiceIntent) {
        scope.launch {
            val outcome = dispatcher.dispatch(intent)
            handleDispatchOutcome(outcome)
        }
    }

    fun onRouteChanged(route: BlindNavRoute) {
        conversationStateManager.recordScreen(route)
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        scope.launch {
            repository.updateWakeWordEnabled(enabled)
        }
    }

    private fun onWakeWordDetected() {
        startCommandListening(TriggerSource.WAKE_WORD)
    }

    private fun handleRecognizedHypotheses(matches: List<String>) {
        val transcript = matches.firstOrNull().orEmpty()
        _state.value = GlobalAssistantState.Processing(transcript)
        audioFeedbackManager.playProcessingCue()

        val expectation = conversationStateManager.activeExpectation()
        val parsed = VoiceIntentParser.parseHypotheses(matches, expectation)
        scope.launch {
            val outcome = dispatcher.dispatch(parsed)
            handleDispatchOutcome(outcome)
        }
    }

    private fun handleDispatchOutcome(outcome: DispatchResult) {
        if (outcome.isError) {
            audioFeedbackManager.playErrorCue()
        } else if (outcome.spokenFeedback != null) {
            audioFeedbackManager.playConfirmationCue()
        }

        val feedback = outcome.spokenFeedback
        if (feedback.isNullOrBlank()) {
            if (outcome.shouldMuteAudio != true && !audioFeedbackManager.ttsManager.isSpeaking.value) {
                refreshReadyState()
                scheduleWakeWordResume()
            } else {
                refreshReadyState()
            }
            return
        }

        speakAndUpdateState(
            message = feedback,
            awaitFollowUp = outcome.awaitFollowUpSpeech,
            priority = outcome.priority,
            category = outcome.audioCategory
        )
    }

    private fun speakAndUpdateState(
        message: String,
        awaitFollowUp: Boolean,
        priority: SpeechPriority = SpeechPriority.SYSTEM,
        category: AssistiveAudioCategory = AssistiveAudioCategory.ASSISTANT_RESPONSE
    ) {
        pendingFollowUpAfterSpeech = awaitFollowUp
        val promptBanner = conversationStateManager.currentPromptBanner()
        _state.value = GlobalAssistantState.Speaking(message = message, promptBanner = promptBanner)

        val spoken = audioPriorityManager.speak(
            text = message,
            category = category,
            forceInterrupt = true,
            bypassMute = true
        )

        if (!spoken && !audioFeedbackManager.ttsManager.isReady.value) {
            // Engine still initializing; do not spin follow-up listener yet
            pendingFollowUpAfterSpeech = false
            refreshReadyState()
            return
        }

        if (awaitFollowUp) {
            followUpWatchJob?.cancel()
            followUpWatchJob = scope.launch {
                // Wait briefly for TTS onStart, then wait for TTS completion
                delay(180L)
                var guardTicks = 0
                while (audioFeedbackManager.ttsManager.isSpeaking.value && guardTicks < 80) {
                    delay(150L)
                    guardTicks += 1
                }
                delay(320L)
                if (pendingFollowUpAfterSpeech && isForeground && PermissionHelper.hasAudioPermission(appContext)) {
                    pendingFollowUpAfterSpeech = false
                    startCommandListening(TriggerSource.FOLLOW_UP_PROMPT)
                } else {
                    pendingFollowUpAfterSpeech = false
                    refreshReadyState()
                }
            }
        }
    }

    fun refreshHandsFreeListening() {
        syncWakeWordAndStartupGreeting()
        if (!isCommandCaptureActive) refreshReadyState()
    }

    private fun syncWakeWordAndStartupGreeting() {
        val micGranted = PermissionHelper.hasAudioPermission(appContext)
        if (isForeground &&
            onboardingCompleted &&
            !hasAnnouncedWelcome &&
            audioFeedbackManager.ttsManager.isReady.value
        ) {
            hasAnnouncedWelcome = true
            speakAndUpdateState(SafetyConstants.STARTUP_READY_ANNOUNCEMENT, awaitFollowUp = false)
            return
        }

        wakeWordDetector.configure(
            enabled = _wakeWordEnabled.value,
            foreground = isForeground && onboardingCompleted,
            suppressedForSpeechOrCommand = isCommandCaptureActive ||
                audioFeedbackManager.ttsManager.isSpeaking.value ||
                pendingFollowUpAfterSpeech ||
                !micGranted
        )
    }

    private fun scheduleWakeWordResume() {
        wakeResumeJob?.cancel()
        wakeResumeJob = scope.launch {
            delay(350L)
            syncWakeWordAndStartupGreeting()
            if (_state.value !is GlobalAssistantState.Error &&
                _state.value !is GlobalAssistantState.Listening
            ) {
                refreshReadyState()
            }
        }
    }

    private fun refreshReadyState() {
        val micPerm = PermissionHelper.hasAudioPermission(appContext)
        val cap = speechRecognitionManager.capability.value
        if (cap == SpeechRecognitionCapability.UNAVAILABLE && !micPerm) {
            _state.value = GlobalAssistantState.MicrophoneUnavailable(
                "Speech recognition unavailable and microphone permission not granted."
            )
            return
        }
        val wwState = wakeWordDetector.state.value
        val wakeActive = wwState is WakeWordState.ListeningForeground
        val detail = when {
            !micPerm -> "Tap Speak to grant microphone access."
            wakeActive -> "Listening. Say a command, or say \"Hey BlindNav\" for more."
            !_wakeWordEnabled.value -> "Wake word off. Tap Speak for voice commands."
            wwState is WakeWordState.LoadingModel -> "Loading offline wake-word model..."
            wwState is WakeWordState.Unavailable -> "Tap Speak for voice commands (wake word unavailable)."
            else -> "Ready. Say \"Hey BlindNav\" or tap Speak."
        }
        _state.value = GlobalAssistantState.Ready(
            statusDetail = detail,
            wakeWordActive = wakeActive,
            promptBanner = conversationStateManager.currentPromptBanner()
        )
    }
}
