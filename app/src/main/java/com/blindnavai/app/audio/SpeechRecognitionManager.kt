package com.blindnavai.app.audio

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class SpeechRecognitionCapability(val disclosureLabel: String) {
    ON_DEVICE("On-device offline speech recognition active"),
    ONLINE_FALLBACK("On-device recognizer unavailable; using system recognizer (may use online fallback)"),
    UNAVAILABLE("Speech recognition service unavailable on this device")
}

object SpeechCapabilityEvaluator {
    fun evaluate(
        isOnDeviceAvailable: Boolean,
        isSystemRecognitionAvailable: Boolean
    ): SpeechRecognitionCapability {
        return when {
            isOnDeviceAvailable -> SpeechRecognitionCapability.ON_DEVICE
            isSystemRecognitionAvailable -> SpeechRecognitionCapability.ONLINE_FALLBACK
            else -> SpeechRecognitionCapability.UNAVAILABLE
        }
    }
}

sealed class VoiceListeningState {
    data object Idle : VoiceListeningState()
    data object PreparingMic : VoiceListeningState()
    data object Listening : VoiceListeningState()
    data class Result(
        val transcript: String,
        val command: VoiceCommand,
        val capabilityUsed: SpeechRecognitionCapability
    ) : VoiceListeningState()

    data class Error(val message: String, val errorCode: Int = -1) : VoiceListeningState()
}

/**
 * Push-to-talk Android SpeechRecognizer manager.
 *
 * - Never performs always-listening background capture.
 * - Prefers on-device speech recognition (API 31+) and discloses online fallback explicitly.
 * - Releases recognizer resources when stopped, backgrounded, or destroyed.
 */
class SpeechRecognitionManager(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var usingOnDeviceRecognizer: Boolean = false
    private var retriedWithSystemRecognizer: Boolean = false

    private val _capability = MutableStateFlow(detectCapability())
    val capability: StateFlow<SpeechRecognitionCapability> = _capability.asStateFlow()

    private val _state = MutableStateFlow<VoiceListeningState>(VoiceListeningState.Idle)
    val state: StateFlow<VoiceListeningState> = _state.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _commands = MutableSharedFlow<VoiceCommand>(extraBufferCapacity = 8)
    val commands: SharedFlow<VoiceCommand> = _commands.asSharedFlow()

    private var onSessionEndedCallback: (() -> Unit)? = null
    private var onDictationResultCallback: ((String) -> Unit)? = null
    private var onHypothesesResultCallback: ((List<String>) -> Unit)? = null

    fun refreshCapability(): SpeechRecognitionCapability {
        val evaluated = detectCapability()
        _capability.value = evaluated
        return evaluated
    }

    fun isRecognitionAvailable(): Boolean =
        refreshCapability() != SpeechRecognitionCapability.UNAVAILABLE

    private fun detectCapability(): SpeechRecognitionCapability {
        val onDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }
                .getOrDefault(false)
        } else {
            false
        }
        val systemAvailable = runCatching {
            SpeechRecognizer.isRecognitionAvailable(appContext)
        }.getOrDefault(false)
        return SpeechCapabilityEvaluator.evaluate(onDevice, systemAvailable)
    }

    fun markPreparingMic() {
        _partialTranscript.value = ""
        _state.value = VoiceListeningState.PreparingMic
    }

    fun startPushToTalk(onSessionEnded: () -> Unit = {}) {
        startInternal(onDictationResult = null, onHypothesesResult = null, onSessionEnded = onSessionEnded)
    }

    fun startDictation(
        onDictatedText: (String) -> Unit,
        onSessionEnded: () -> Unit = {}
    ) {
        startInternal(onDictationResult = onDictatedText, onHypothesesResult = null, onSessionEnded = onSessionEnded)
    }

    fun startConversationalCapture(
        onHypotheses: (List<String>) -> Unit,
        onSessionEnded: () -> Unit = {}
    ) {
        startInternal(
            onDictationResult = null,
            onHypothesesResult = onHypotheses,
            onSessionEnded = onSessionEnded
        )
    }

    private fun startInternal(
        onDictationResult: ((String) -> Unit)?,
        onHypothesesResult: ((List<String>) -> Unit)?,
        onSessionEnded: () -> Unit
    ) {
        mainHandler.post {
            onDictationResultCallback = onDictationResult
            onHypothesesResultCallback = onHypothesesResult
            onSessionEndedCallback = onSessionEnded
            val cap = refreshCapability()
            if (cap == SpeechRecognitionCapability.UNAVAILABLE) {
                _state.value = VoiceListeningState.Error(
                    "Speech recognition service is not available on this device."
                )
                onDictationResultCallback = null
                onHypothesesResultCallback = null
                finishSessionCallback()
                return@post
            }

            // Recreate cleanly if needed and choose on-device recognizer when supported
            retriedWithSystemRecognizer = false
            startRecognizerOnMain(useOnDevice = cap == SpeechRecognitionCapability.ON_DEVICE &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        }
    }

    private fun startRecognizerOnMain(useOnDevice: Boolean) {
        runCatching { speechRecognizer?.destroy() }
        usingOnDeviceRecognizer = useOnDevice
        speechRecognizer = if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } else {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        }.apply {
            setRecognitionListener(recognitionListener)
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            if (useOnDevice) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        }

        _partialTranscript.value = ""
        _state.value = VoiceListeningState.Listening
        runCatching {
                speechRecognizer?.startListening(intent)
            }.onFailure { error ->
                _state.value = VoiceListeningState.Error(
                    error.message ?: "Unable to start microphone speech recognizer."
                )
                releaseRecognizerOnMain()
                finishSessionCallback()
            }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            releaseRecognizerOnMain()
            if (_state.value is VoiceListeningState.Listening ||
                _state.value is VoiceListeningState.PreparingMic
            ) {
                _state.value = VoiceListeningState.Idle
            }
            finishSessionCallback()
        }
    }

    fun cancelAndRelease() {
        mainHandler.post {
            runCatching { speechRecognizer?.cancel() }
            releaseRecognizerOnMain()
            _state.value = VoiceListeningState.Idle
            finishSessionCallback()
        }
    }

    fun destroy() {
        cancelAndRelease()
    }

    private fun releaseRecognizerOnMain() {
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        _partialTranscript.value = ""
    }

    private fun finishSessionCallback() {
        onDictationResultCallback = null
        onHypothesesResultCallback = null
        val cb = onSessionEndedCallback
        onSessionEndedCallback = null
        cb?.invoke()
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.value = VoiceListeningState.Listening
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            if (usingOnDeviceRecognizer &&
                !retriedWithSystemRecognizer &&
                (error == 12 || error == 13 || error == 14) &&
                SpeechRecognizer.isRecognitionAvailable(appContext)
            ) {
                retriedWithSystemRecognizer = true
                startRecognizerOnMain(useOnDevice = false)
                return
            }
            val message = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error."
                SpeechRecognizer.ERROR_CLIENT -> "Speech recognizer client error."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    "Microphone permission is required for push-to-talk voice commands."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    "Offline speech pack unavailable and network timed out."
                SpeechRecognizer.ERROR_NO_MATCH ->
                    "Could not match a voice command. Say Help or tap a button."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    "Speech recognizer is busy. Please try again."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    "No speech detected after tapping the microphone."
                else -> "Voice recognition failed (code $error)."
            }
            releaseRecognizerOnMain()
            finishSessionCallback()
            _state.value = VoiceListeningState.Error(message, error)
        }

        override fun onResults(results: Bundle?) {
            val matches = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
            val primaryTranscript = matches.firstOrNull().orEmpty()
            val cap = _capability.value
            val dictationCb = onDictationResultCallback
            val hypothesesCb = onHypothesesResultCallback
            onDictationResultCallback = null
            onHypothesesResultCallback = null
            releaseRecognizerOnMain()
            finishSessionCallback()

            if (primaryTranscript.isBlank()) {
                _state.value = VoiceListeningState.Error("No speech recognized.")
                return
            }

            if (dictationCb != null) {
                _state.value = VoiceListeningState.Idle
                dictationCb(primaryTranscript)
                return
            }

            if (hypothesesCb != null) {
                _state.value = VoiceListeningState.Idle
                hypothesesCb(matches)
                return
            }

            val parsed = VoiceCommandProcessor.processHypotheses(matches)
            _state.value = VoiceListeningState.Result(
                transcript = primaryTranscript,
                command = parsed,
                capabilityUsed = cap
            )
            _commands.tryEmit(parsed)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (partial.isNotEmpty()) {
                _partialTranscript.value = partial
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
