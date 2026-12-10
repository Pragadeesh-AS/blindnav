package com.blindnavai.app.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.blindnavai.app.utilities.PermissionHelper
import com.blindnavai.app.utilities.SafetyConstants
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException

sealed class WakeWordState {
    data object Uninitialized : WakeWordState()
    data object LoadingModel : WakeWordState()
    data object ReadyIdle : WakeWordState()
    data object ListeningForeground : WakeWordState()
    data object PausedForSpeech : WakeWordState()
    data object PausedBackground : WakeWordState()
    data object DisabledByUser : WakeWordState()
    data object PermissionMissing : WakeWordState()
    data class Unavailable(val reason: String) : WakeWordState()
}

data class WakeWordDetection(
    val phrase: String,
    val timestampMs: Long
)

/**
 * Pure-Kotlin Vosk JSON grammar matcher and foreground wake-word gating rules.
 */
object WakeWordMatcher {
    const val SAMPLE_RATE_HZ = 16000.0f
    private val directCommands = setOf(
        "start navigation", "stop navigation", "start object detection", "stop object detection",
        "open reading", "scan text", "open settings", "go home", "repeat", "open history", "help"
    )
    val grammarJson = (directCommands + listOf("hey blind nav", "blind nav", "[unk]"))
        .joinToString(prefix = "[", postfix = "]") { "\"$it\"" }

    private val partialRegex = Regex("\"partial\"\\s*:\\s*\"([^\"]*)\"")
    private val textRegex = Regex("\"text\"\\s*:\\s*\"([^\"]*)\"")

    fun extractWakePhrase(voskResultJson: String?): String? {
        if (voskResultJson.isNullOrBlank()) return null
        val candidate = partialRegex.find(voskResultJson)?.groupValues?.getOrNull(1)
            ?: textRegex.find(voskResultJson)?.groupValues?.getOrNull(1)
            ?: return null
        val normalized = candidate
            .lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isEmpty() || normalized == "unk") return null

        return when {
            normalized.contains("hey blindnav") ||
                normalized.contains("hey blind nav") ||
                normalized == "blindnav" ||
                normalized == "blind nav" -> "Hey BlindNav"
            else -> null
        }
    }

    fun extractFinalCommand(json: String?): String? =
        json?.let { textRegex.find(it)?.groupValues?.get(1) }?.takeIf { it in directCommands }

    fun shouldCaptureMicrophone(
        wakeWordEnabled: Boolean,
        isForeground: Boolean,
        hasMicPermission: Boolean,
        isSuppressedForTtsOrCapture: Boolean
    ): Boolean {
        return wakeWordEnabled &&
            isForeground &&
            hasMicPermission &&
            !isSuppressedForTtsOrCapture
    }
}

/**
 * On-device foreground-only "Hey BlindNav" wake-word detector backed by Vosk's
 * offline Kaldi grammar engine over AudioRecord (never uses Android SpeechRecognizer
 * in a restart loop).
 */
class WakeWordDetector(
    context: Context,
    private val triggerCooldownMs: Long = 2200L
) : RecognitionListener {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var voskModel: Model? = null
    private var recognizer: Recognizer? = null
    private var speechService: SpeechService? = null

    private var isModelLoading = false
    private var isForeground = false
    private var wakeEnabled = true
    private var isSuppressed = false
    private var lastTriggerMs = 0L

    private val _state = MutableStateFlow<WakeWordState>(WakeWordState.Uninitialized)
    val state: StateFlow<WakeWordState> = _state.asStateFlow()

    private val _detections = MutableSharedFlow<WakeWordDetection>(extraBufferCapacity = 4)
    val detections: SharedFlow<WakeWordDetection> = _detections.asSharedFlow()

    @Synchronized
    fun configure(
        enabled: Boolean,
        foreground: Boolean,
        suppressedForSpeechOrCommand: Boolean
    ) {
        wakeEnabled = enabled
        isForeground = foreground
        isSuppressed = suppressedForSpeechOrCommand
        evaluateAndApplyState()
    }

    @Synchronized
    fun pauseAndReleaseMicrophone(reasonState: WakeWordState = WakeWordState.PausedForSpeech) {
        isSuppressed = true
        stopServiceInternal()
        if (!wakeEnabled) {
            _state.value = WakeWordState.DisabledByUser
        } else if (!isForeground) {
            _state.value = WakeWordState.PausedBackground
        } else {
            _state.value = reasonState
        }
    }

    @Synchronized
    fun onForegroundChanged(foreground: Boolean) {
        isForeground = foreground
        evaluateAndApplyState()
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        wakeEnabled = enabled
        evaluateAndApplyState()
    }

    @Synchronized
    fun setSuppressed(suppressed: Boolean) {
        isSuppressed = suppressed
        evaluateAndApplyState()
    }

    @Synchronized
    private fun evaluateAndApplyState() {
        if (!wakeEnabled) {
            stopServiceInternal()
            _state.value = WakeWordState.DisabledByUser
            return
        }
        if (!isForeground) {
            stopServiceInternal()
            _state.value = WakeWordState.PausedBackground
            return
        }
        if (!PermissionHelper.hasAudioPermission(appContext)) {
            stopServiceInternal()
            _state.value = WakeWordState.PermissionMissing
            return
        }
        if (isSuppressed) {
            stopServiceInternal()
            _state.value = WakeWordState.PausedForSpeech
            return
        }

        if (voskModel == null) {
            startModelLoadIfNeeded()
            return
        }

        startServiceIfNeeded()
    }

    private fun startModelLoadIfNeeded() {
        if (isModelLoading) return
        isModelLoading = true
        _state.value = WakeWordState.LoadingModel
        runCatching { LibVosk.setLogLevel(LogLevel.WARNINGS) }

        StorageService.unpack(
            appContext,
            SafetyConstants.VOSK_WAKE_MODEL_ASSET,
            "vosk-model",
            { model ->
                synchronized(this@WakeWordDetector) {
                    isModelLoading = false
                    voskModel = model
                    _state.value = WakeWordState.ReadyIdle
                    evaluateAndApplyState()
                }
            },
            { exception: IOException ->
                synchronized(this@WakeWordDetector) {
                    isModelLoading = false
                    _state.value = WakeWordState.Unavailable(
                        exception.message ?: "Offline wake-word model unavailable."
                    )
                }
            }
        )
    }

    @Synchronized
    private fun startServiceIfNeeded() {
        val model = voskModel ?: return
        if (speechService != null) {
            _state.value = WakeWordState.ListeningForeground
            return
        }

        runCatching {
            val rec = recognizer ?: Recognizer(
                model,
                WakeWordMatcher.SAMPLE_RATE_HZ,
                WakeWordMatcher.grammarJson
            ).also { recognizer = it }

            val service = SpeechService(rec, WakeWordMatcher.SAMPLE_RATE_HZ)
            speechService = service
            service.startListening(this)
            _state.value = WakeWordState.ListeningForeground
        }.onFailure { error ->
            stopServiceInternal()
            _state.value = WakeWordState.Unavailable(
                error.message ?: "Wake-word microphone initialization failed."
            )
        }
    }

    @Synchronized
    private fun stopServiceInternal() {
        runCatching { speechService?.stop() }
        runCatching { speechService?.shutdown() }
        speechService = null
        runCatching { recognizer?.reset() }
    }

    @Synchronized
    fun destroy() {
        stopServiceInternal()
        runCatching { recognizer?.close() }
        recognizer = null
        runCatching { voskModel?.close() }
        voskModel = null
        _state.value = WakeWordState.Uninitialized
    }

    override fun onPartialResult(hypothesis: String?) {
        handleHypothesis(hypothesis)
    }

    override fun onResult(hypothesis: String?) {
        handleHypothesis(hypothesis)
    }

    override fun onFinalResult(hypothesis: String?) {
        handleHypothesis(hypothesis)
    }

    override fun onError(exception: Exception?) {
        mainHandler.post {
            synchronized(this@WakeWordDetector) {
                stopServiceInternal()
                _state.value = WakeWordState.Unavailable(
                    exception?.message ?: "Wake-word listener stopped unexpectedly."
                )
            }
        }
    }

    override fun onTimeout() {
        synchronized(this) {
            runCatching { recognizer?.reset() }
        }
    }

    private fun handleHypothesis(rawJson: String?) {
        val matched = WakeWordMatcher.extractWakePhrase(rawJson)
            ?: WakeWordMatcher.extractFinalCommand(rawJson) ?: return
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (!WakeWordMatcher.shouldCaptureMicrophone(
                    wakeWordEnabled = wakeEnabled,
                    isForeground = isForeground,
                    hasMicPermission = PermissionHelper.hasAudioPermission(appContext),
                    isSuppressedForTtsOrCapture = isSuppressed
                )
            ) {
                return
            }
            if ((now - lastTriggerMs) < triggerCooldownMs) {
                return
            }
            lastTriggerMs = now
            // Immediately release AudioRecord before handing mic to SpeechRecognizer
            pauseAndReleaseMicrophone(WakeWordState.PausedForSpeech)
        }
        _detections.tryEmit(WakeWordDetection(phrase = matched, timestampMs = now))
    }
}
