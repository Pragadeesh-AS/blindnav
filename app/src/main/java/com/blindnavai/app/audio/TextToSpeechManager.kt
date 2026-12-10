package com.blindnavai.app.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.blindnavai.app.utilities.CooldownTracker
import com.blindnavai.app.utilities.SafetyConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class TtsLanguageStatus(
    val isEngineReady: Boolean = false,
    val activeVoiceLocale: String = "Initializing...",
    val activeLanguageTag: String = "",
    val isDefaultLocaleSupported: Boolean = false,
    val isOfflineVoiceInstalled: Boolean = false,
    val installedOfflineVoiceCount: Int = 0,
    val statusDetail: String = "Initializing Android Text-to-Speech..."
)

data class TtsVoiceLocaleOption(
    val languageTag: String,
    val displayName: String,
    val isSupported: Boolean,
    val isOfflineVoiceInstalled: Boolean
)

object TtsLanguageHelper {
    val PREFERRED_LOCALES: List<Locale> = listOf(
        Locale.US,
        Locale.UK,
        Locale("en", "IN"),
        Locale("es", "ES"),
        Locale.FRANCE,
        Locale.GERMANY,
        Locale.ITALY,
        Locale("pt", "BR")
    )

    fun resolveLocale(languageTag: String, fallback: Locale = Locale.getDefault()): Locale {
        val clean = languageTag.trim()
        if (clean.isEmpty()) return fallback
        val parsed = Locale.forLanguageTag(clean)
        return if (parsed.language.isNullOrBlank()) fallback else parsed
    }

    fun isAvailabilitySupported(result: Int): Boolean {
        return result != TextToSpeech.LANG_MISSING_DATA &&
            result != TextToSpeech.LANG_NOT_SUPPORTED &&
            result >= TextToSpeech.LANG_AVAILABLE
    }
}

/**
 * Shared Android Text-to-Speech manager used by both Navigation Assistant (priority-queued
 * obstacle alerts with cooldowns and mute) and Reading Assistant (chunked long-text playback
 * with position-preserving pause, resume, stop, and repeat).
 */
class TextToSpeechManager(context: Context) : TextToSpeech.OnInitListener {

    companion object {
        private const val DOC_UTTERANCE_PREFIX = "doc_"
    }

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = TextToSpeech(appContext, this)
    private val cooldownTracker = CooldownTracker()
    private val readingController = ChunkedReadingController()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _spokenCaption = MutableStateFlow<String?>(null)
    val spokenCaption: StateFlow<String?> = _spokenCaption.asStateFlow()
    private val captionLock = Any()
    private val pendingCaptions = mutableMapOf<String, String>()
    private var speakingCaptionId: String? = null

    private fun clearCaption(id: String? = null) = synchronized(captionLock) {
        if (id == null) pendingCaptions.clear() else pendingCaptions.remove(id)
        if (id == null || id == speakingCaptionId) {
            speakingCaptionId = null
            _spokenCaption.value = null
        }
    }

    private fun enqueueSpeech(text: String, mode: Int, id: String): Boolean {
        synchronized(captionLock) {
            if (mode == TextToSpeech.QUEUE_FLUSH) clearCaption()
            pendingCaptions[id] = text
        }
        val accepted = tts?.speak(text, mode, null, id) == TextToSpeech.SUCCESS
        if (!accepted) clearCaption(id)
        return accepted
    }

    private val _lastSpokenText = MutableStateFlow("")
    val lastSpokenText: StateFlow<String> = _lastSpokenText.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isSuppressedForMicrophone = MutableStateFlow(false)
    val isSuppressedForMicrophone: StateFlow<Boolean> = _isSuppressedForMicrophone.asStateFlow()

    private val _readingState = MutableStateFlow<ReadingPlaybackState>(ReadingPlaybackState.Idle)
    val readingState: StateFlow<ReadingPlaybackState> = _readingState.asStateFlow()

    private val _languageStatus = MutableStateFlow(TtsLanguageStatus())
    val languageStatus: StateFlow<TtsLanguageStatus> = _languageStatus.asStateFlow()

    private val _availableLocales = MutableStateFlow<List<TtsVoiceLocaleOption>>(emptyList())
    val availableLocales: StateFlow<List<TtsVoiceLocaleOption>> = _availableLocales.asStateFlow()

    @Volatile
    private var currentPriority: SpeechPriority = SpeechPriority.SYSTEM

    @Volatile
    private var speechRate: Float = SafetyConstants.DEFAULT_SPEECH_RATE

    @Volatile
    private var speechPitch: Float = SafetyConstants.DEFAULT_SPEECH_PITCH

    @Volatile
    private var selectedLanguageTag: String = ""

    @Volatile
    private var activeUtteranceId: String? = null

    private var pendingUtterance: Pair<String, SpeechPriority>? = null

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            _isReady.value = false
            _languageStatus.value = TtsLanguageStatus(
                isEngineReady = false,
                activeVoiceLocale = "Unavailable",
                isDefaultLocaleSupported = false,
                isOfflineVoiceInstalled = false,
                installedOfflineVoiceCount = 0,
                statusDetail = "Android Text-to-Speech initialization failed on this device."
            )
            return
        }

        val engine = tts ?: return
        engine.setSpeechRate(speechRate)
        engine.setPitch(speechPitch)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                synchronized(captionLock) {
                    pendingCaptions.remove(utteranceId)?.let { text ->
                        speakingCaptionId = utteranceId
                        _spokenCaption.value = text
                    }
                }
                _isSpeaking.value = true
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                clearCaption(utteranceId)
            }

            override fun onDone(utteranceId: String?) {
                clearCaption(utteranceId)
                handleUtteranceFinished(utteranceId)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                clearCaption(utteranceId)
                handleUtteranceError(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                clearCaption(utteranceId)
                handleUtteranceError(utteranceId)
            }
        })
        _isReady.value = true
        applySelectedLocale(engine)
        refreshAvailableLocales(engine)
        pendingUtterance?.let { (text, priority) ->
            pendingUtterance = null
            speak(text, priority, forceInterrupt = true)
        }
    }

    fun refreshVoiceStatus() {
        val engine = tts ?: return
        if (!_isReady.value) return
        applySelectedLocale(engine)
        refreshAvailableLocales(engine)
    }

    private fun applySelectedLocale(engine: TextToSpeech) {
        val deviceLocale = Locale.getDefault()
        val requestedLocale = TtsLanguageHelper.resolveLocale(selectedLanguageTag, deviceLocale)
        val requestedResult = runCatching { engine.setLanguage(requestedLocale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        val requestedSupported = TtsLanguageHelper.isAvailabilitySupported(requestedResult)

        val activeLocale = if (requestedSupported) {
            requestedLocale
        } else {
            val usResult = runCatching { engine.setLanguage(Locale.US) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (TtsLanguageHelper.isAvailabilitySupported(usResult)) {
                Locale.US
            } else {
                requestedLocale
            }
        }

        val offlineVoices = runCatching {
            engine.voices?.filter { !it.isNetworkConnectionRequired }.orEmpty()
        }.getOrDefault(emptyList())

        val offlineMatchForActive = offlineVoices.any { voice ->
            val vLocale = voice.locale
            vLocale != null && vLocale.language.equals(activeLocale.language, ignoreCase = true)
        } || (requestedSupported && offlineVoices.isEmpty())

        val modeLabel = if (selectedLanguageTag.isBlank()) "System default" else "Selected language"
        _languageStatus.value = TtsLanguageStatus(
            isEngineReady = true,
            activeVoiceLocale = activeLocale.displayName,
            activeLanguageTag = activeLocale.toLanguageTag(),
            isDefaultLocaleSupported = requestedSupported,
            isOfflineVoiceInstalled = offlineMatchForActive,
            installedOfflineVoiceCount = offlineVoices.size,
            statusDetail = buildString {
                if (requestedSupported) {
                    append("$modeLabel active: ${activeLocale.displayName}")
                } else {
                    append("Voice data missing for ${requestedLocale.displayName}; using ${activeLocale.displayName}.")
                }
                if (offlineVoices.isNotEmpty()) {
                    append(" (${offlineVoices.size} offline voices installed)")
                } else {
                    append(" (Verify offline voice pack in Android TTS settings)")
                }
            }
        )
    }

    private fun refreshAvailableLocales(engine: TextToSpeech) {
        val offlineVoices = runCatching {
            engine.voices?.filter { !it.isNetworkConnectionRequired }.orEmpty()
        }.getOrDefault(emptyList())
        val offlineLanguages = offlineVoices.mapNotNull { it.locale?.language?.lowercase() }.toSet()

        val candidates = linkedMapOf<String, Locale>()
        TtsLanguageHelper.PREFERRED_LOCALES.forEach { locale ->
            candidates[locale.toLanguageTag()] = locale
        }
        runCatching { engine.availableLanguages }.getOrNull()?.forEach { locale ->
            val tag = locale.toLanguageTag()
            if (tag.isNotBlank() && candidates.size < 20) {
                candidates.putIfAbsent(tag, locale)
            }
        }

        val options = buildList {
            val defaultLocale = Locale.getDefault()
            val defaultAvail = runCatching { engine.isLanguageAvailable(defaultLocale) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            add(
                TtsVoiceLocaleOption(
                    languageTag = "",
                    displayName = "System Default (${defaultLocale.displayName})",
                    isSupported = TtsLanguageHelper.isAvailabilitySupported(defaultAvail),
                    isOfflineVoiceInstalled = offlineLanguages.contains(defaultLocale.language.lowercase())
                )
            )
            candidates.values.forEach { locale ->
                val avail = runCatching { engine.isLanguageAvailable(locale) }
                    .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                val supported = TtsLanguageHelper.isAvailabilitySupported(avail)
                val hasOffline = offlineLanguages.contains(locale.language.lowercase())
                if (supported || hasOffline) {
                    add(
                        TtsVoiceLocaleOption(
                            languageTag = locale.toLanguageTag(),
                            displayName = locale.displayName,
                            isSupported = supported,
                            isOfflineVoiceInstalled = hasOffline
                        )
                    )
                }
            }
        }
        _availableLocales.value = options
    }

    private fun handleUtteranceFinished(utteranceId: String?) {
        if (utteranceId != null && utteranceId.startsWith(DOC_UTTERANCE_PREFIX)) {
            val parts = utteranceId.removePrefix(DOC_UTTERANCE_PREFIX).split("_")
            val sessionId = parts.getOrNull(0)?.toLongOrNull()
            val chunkIdx = parts.getOrNull(1)?.toIntOrNull()
            if (sessionId != null && chunkIdx != null) {
                val next = readingController.onChunkCompleted(sessionId, chunkIdx)
                _readingState.value = readingController.currentState()
                if (next != null) {
                    val current = readingController.currentState()
                    val idx = (current as? ReadingPlaybackState.Playing)?.chunkIndex ?: (chunkIdx + 1)
                    speakDocumentChunk(next.first, idx, next.second)
                    return
                }
            }
        }
        val currentActive = activeUtteranceId
        if (currentActive == null || utteranceId == null || utteranceId == currentActive) {
            activeUtteranceId = null
            _isSpeaking.value = false
            currentPriority = SpeechPriority.SYSTEM
        }
    }

    private fun handleUtteranceError(utteranceId: String?) {
        val currentActive = activeUtteranceId
        if (utteranceId != null && currentActive != null && utteranceId != currentActive) {
            // Stale error callback from a previously flushed or stopped utterance; ignore.
            return
        }
        if (utteranceId != null && utteranceId.startsWith(DOC_UTTERANCE_PREFIX)) {
            readingController.pause()
            _readingState.value = readingController.currentState()
        }
        activeUtteranceId = null
        _isSpeaking.value = false
        currentPriority = SpeechPriority.SYSTEM
    }

    fun updateVoiceSettings(
        rate: Float,
        pitch: Float,
        languageTag: String = selectedLanguageTag
    ) {
        speechRate = rate.coerceIn(SafetyConstants.MIN_SPEECH_RATE, SafetyConstants.MAX_SPEECH_RATE)
        speechPitch = pitch.coerceIn(0.7f, 1.5f)
        val languageChanged = languageTag.trim() != selectedLanguageTag
        selectedLanguageTag = languageTag.trim()
        val engine = tts ?: return
        engine.setSpeechRate(speechRate)
        engine.setPitch(speechPitch)
        if (_isReady.value && languageChanged) {
            applySelectedLocale(engine)
        }
    }

    fun setMuted(muted: Boolean) {
        _isMuted.value = muted
        if (muted) {
            stop()
        }
    }

    /**
     * Prevents TTS output from speaking while push-to-talk microphone recognition is active,
     * eliminating speaker-to-mic echo loops.
     */
    fun setSuppressedForMicrophone(active: Boolean) {
        _isSuppressedForMicrophone.value = active
        if (active) {
            stop()
        }
    }

    fun speak(
        text: String,
        priority: SpeechPriority = SpeechPriority.SYSTEM,
        dedupKey: String? = null,
        cooldownMs: Long = 0L,
        globalCooldownMs: Long = 0L,
        forceInterrupt: Boolean = false,
        bypassMute: Boolean = false
    ): Boolean {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return false
        _lastSpokenText.value = cleaned

        if (_isSuppressedForMicrophone.value) {
            return false
        }

        if (_isMuted.value && !bypassMute) {
            return false
        }

        if (!_isReady.value) {
            pendingUtterance = cleaned to priority
            return false
        }

        if (dedupKey != null && cooldownMs > 0L) {
            val allowed = cooldownTracker.shouldTrigger(
                key = dedupKey,
                keyCooldownMs = cooldownMs,
                globalCooldownMs = globalCooldownMs
            )
            if (!allowed) return false
        }

        val shouldFlush = forceInterrupt ||
            priority == SpeechPriority.CRITICAL_SAFETY ||
            !_isSpeaking.value ||
            priority.level >= currentPriority.level

        if (_isSpeaking.value && priority.level < currentPriority.level && !forceInterrupt) {
            return false
        }

        // Preserve reading chunk position if a higher-priority navigation/safety alert interrupts
        if (shouldFlush && readingController.currentState() is ReadingPlaybackState.Playing) {
            readingController.pause()
            _readingState.value = readingController.currentState()
        }

        val queueMode = if (shouldFlush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        currentPriority = priority
        val utteranceId = UUID.randomUUID().toString()
        activeUtteranceId = utteranceId
        return enqueueSpeech(cleaned, queueMode, utteranceId)
    }

    fun speakDocument(
        fullText: String,
        bypassMute: Boolean = false
    ): Boolean {
        if (_isSuppressedForMicrophone.value) return false
        if (_isMuted.value && !bypassMute) return false
        val started = readingController.start(fullText) ?: return false
        _readingState.value = readingController.currentState()
        _lastSpokenText.value = fullText.trim()
        speakDocumentChunk(started.first, 0, started.second)
        return true
    }

    fun pauseReading(): Boolean {
        val paused = readingController.pause()
        if (paused) {
            activeUtteranceId = null
            clearCaption()
            tts?.stop()
            _isSpeaking.value = false
            _readingState.value = readingController.currentState()
        }
        return paused
    }

    fun resumeReading(): Boolean {
        if (_isSuppressedForMicrophone.value) return false
        val resumed = readingController.resume() ?: return false
        val state = readingController.currentState()
        _readingState.value = state
        val chunkIdx = (state as? ReadingPlaybackState.Playing)?.chunkIndex ?: 0
        speakDocumentChunk(resumed.first, chunkIdx, resumed.second)
        return true
    }

    fun repeatReading(): Boolean {
        val repeated = readingController.repeat() ?: return false
        _readingState.value = readingController.currentState()
        speakDocumentChunk(repeated.first, 0, repeated.second)
        return true
    }

    fun stopReading() {
        activeUtteranceId = null
        readingController.stop()
        clearCaption()
        tts?.stop()
        _isSpeaking.value = false
        currentPriority = SpeechPriority.SYSTEM
        _readingState.value = readingController.currentState()
    }

    private fun speakDocumentChunk(sessionId: Long, chunkIndex: Int, chunkText: String) {
        if (!_isReady.value) return
        currentPriority = SpeechPriority.READING
        _isSpeaking.value = true
        val utteranceId = "$DOC_UTTERANCE_PREFIX${sessionId}_$chunkIndex"
        activeUtteranceId = utteranceId
        enqueueSpeech(chunkText, TextToSpeech.QUEUE_FLUSH, utteranceId)
    }

    fun repeatLast(bypassMute: Boolean = true) {
        val last = _lastSpokenText.value
        if (last.isNotBlank()) {
            speak(last, SpeechPriority.READING, forceInterrupt = true, bypassMute = bypassMute)
        }
    }

    fun stop() {
        activeUtteranceId = null
        if (readingController.currentState() is ReadingPlaybackState.Playing) {
            readingController.pause()
            _readingState.value = readingController.currentState()
        }
        clearCaption()
        tts?.stop()
        _isSpeaking.value = false
        currentPriority = SpeechPriority.SYSTEM
    }

    fun resetCooldowns() {
        cooldownTracker.reset()
    }

    fun shutdown() {
        readingController.clearDocument()
        _readingState.value = ReadingPlaybackState.Idle
        clearCaption()
        tts?.stop()
        tts?.shutdown()
        tts = null
        _isReady.value = false
        _isSpeaking.value = false
    }
}
