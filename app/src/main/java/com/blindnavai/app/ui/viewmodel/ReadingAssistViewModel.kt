package com.blindnavai.app.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.blindnavai.app.accessibility.HapticPattern
import com.blindnavai.app.audio.AssistiveAudioCategory
import com.blindnavai.app.audio.ReadingPlaybackState
import com.blindnavai.app.audio.SpeechPriority
import com.blindnavai.app.audio.TtsLanguageStatus
import com.blindnavai.app.camera.CameraSessionStatus
import com.blindnavai.app.camera.SharedCameraManager
import com.blindnavai.app.ml.FrameQualityAnalyzer
import com.blindnavai.app.ml.FrameQualityStatus
import com.blindnavai.app.ml.MlKitTextRecognizer
import com.blindnavai.app.utilities.AppContainer
import com.blindnavai.app.utilities.ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReadingUiState(
    val isProcessing: Boolean = false,
    val recognizedText: String = "",
    val blockCount: Int = 0,
    val detectedMultiColumn: Boolean = false,
    val statusMessage: String = "Point the camera at a book, document, or signboard, or import an image from gallery.",
    val qualityWarning: String? = null,
    val ocrScriptDescription: String = MlKitTextRecognizer.SUPPORTED_OCR_SCRIPT,
    val lastInferenceMs: Long = 0L,
    val autoReadEnabled: Boolean = true,
    val isSavedToHistory: Boolean = false
)

class ReadingAssistViewModel(
    private val container: AppContainer
) : ViewModel() {

    companion object {
        const val CAMERA_OWNER_ID = "reading_assistant"
    }

    val sharedCameraManager: SharedCameraManager = container.sharedCameraManager
    val cameraStatus: StateFlow<CameraSessionStatus> = sharedCameraManager.sessionStatus
    val playbackState: StateFlow<ReadingPlaybackState> = container.ttsManager.readingState
    val ttsLanguageStatus: StateFlow<TtsLanguageStatus> = container.ttsManager.languageStatus

    private val _uiState = MutableStateFlow(ReadingUiState())
    val uiState: StateFlow<ReadingUiState> = _uiState.asStateFlow()

    @Volatile
    private var autoReadEnabled: Boolean = true

    init {
        viewModelScope.launch {
            container.repository.userPreferences.collect { prefs ->
                autoReadEnabled = prefs.autoReadScannedText
                _uiState.update { it.copy(autoReadEnabled = prefs.autoReadScannedText) }
            }
        }
    }

    fun captureAndReadDocument() {
        if (_uiState.value.isProcessing) return
        container.ttsManager.stopReading()
        _uiState.update {
            it.copy(
                isProcessing = true,
                qualityWarning = null,
                statusMessage = "Capturing document image...",
                isSavedToHistory = false
            )
        }
        container.hapticFeedbackManager.vibrate(HapticPattern.CONFIRMATION)
        container.ttsManager.speak("Scanning text.", SpeechPriority.SYSTEM, forceInterrupt = true)

        sharedCameraManager.captureHighQualityDocument(
            ownerId = CAMERA_OWNER_ID,
            onCaptured = { bitmap ->
                processBitmapForOcr(bitmap)
            },
            onError = { error ->
                val message = error.message ?: "Failed to capture document image."
                _uiState.update { it.copy(isProcessing = false, statusMessage = message) }
                container.hapticFeedbackManager.vibrate(HapticPattern.ERROR)
                container.ttsManager.speak(message, SpeechPriority.SYSTEM, forceInterrupt = true)
            }
        )
    }

    fun scanAgain(isCameraReady: Boolean) {
        container.ttsManager.stopReading()
        if (isCameraReady) {
            captureAndReadDocument()
        } else {
            _uiState.update {
                it.copy(
                    recognizedText = "",
                    blockCount = 0,
                    qualityWarning = null,
                    isSavedToHistory = false,
                    statusMessage = "Ready to scan. Frame text or import an image from gallery."
                )
            }
            container.ttsManager.speak(
                "Ready to scan again.",
                SpeechPriority.SYSTEM,
                forceInterrupt = true
            )
        }
    }

    fun importAndReadDocument(context: Context, uri: Uri) {
        if (_uiState.value.isProcessing) return
        container.ttsManager.stopReading()
        _uiState.update {
            it.copy(
                isProcessing = true,
                qualityWarning = null,
                statusMessage = "Importing image from gallery and running offline OCR...",
                isSavedToHistory = false
            )
        }
        container.hapticFeedbackManager.vibrate(HapticPattern.CONFIRMATION)
        container.ttsManager.speak("Scanning imported image.", SpeechPriority.SYSTEM, forceInterrupt = true)

        viewModelScope.launch(Dispatchers.IO) {
            val bitmapResult = ImageUtils.decodeUprightBitmapFromUri(context, uri)
            bitmapResult.onSuccess { bitmap ->
                processBitmapForOcr(bitmap)
            }.onFailure { error ->
                val message = error.message ?: "Unable to open selected gallery image."
                _uiState.update { it.copy(isProcessing = false, statusMessage = message) }
                container.hapticFeedbackManager.vibrate(HapticPattern.ERROR)
                container.ttsManager.speak(message, SpeechPriority.SYSTEM, forceInterrupt = true)
            }
        }
    }

    private fun processBitmapForOcr(bitmap: Bitmap) {
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val quality = FrameQualityAnalyzer.analyzeDocumentQuality(bitmap)
                val result = container.textRecognizer.recognize(bitmap)

                result.onSuccess { recognized ->
                    val text = recognized.fullText
                    if (text.isBlank()) {
                        val failureMessage = when (quality.status) {
                            FrameQualityStatus.BLURRY ->
                                "Image appears blurry. Hold steady and tap Scan Again."
                            FrameQualityStatus.TOO_DARK ->
                                "Image is too dark. Turn on the flashlight and tap Scan Again."
                            FrameQualityStatus.LOW_CONTRAST_OR_BLOCKED ->
                                "Image lacks contrast or may be obstructed. Tap Scan Again."
                            FrameQualityStatus.OK ->
                                "No readable Latin-script text found. Frame printed text clearly and tap Scan Again."
                        }
                        _uiState.update {
                            it.copy(
                                isProcessing = false,
                                recognizedText = "",
                                blockCount = 0,
                                qualityWarning = if (quality.status != FrameQualityStatus.OK) failureMessage else null,
                                lastInferenceMs = recognized.inferenceTimeMs,
                                statusMessage = failureMessage
                            )
                        }
                        container.hapticFeedbackManager.vibrate(HapticPattern.ERROR)
                        container.ttsManager.speak(
                            failureMessage,
                            SpeechPriority.READING,
                            forceInterrupt = true
                        )
                    } else {
                        val warning = when (quality.status) {
                            FrameQualityStatus.BLURRY ->
                                "Image looked slightly soft/blurry; verify text accuracy."
                            FrameQualityStatus.TOO_DARK ->
                                "Low lighting detected; flashlight may improve accuracy."
                            else -> null
                        }
                        val layoutHint = if (recognized.detectedMultiColumn) " (multi-column order)" else ""
                        _uiState.update {
                            it.copy(
                                isProcessing = false,
                                recognizedText = text,
                                blockCount = recognized.blocks.size,
                                detectedMultiColumn = recognized.detectedMultiColumn,
                                qualityWarning = warning,
                                lastInferenceMs = recognized.inferenceTimeMs,
                                isSavedToHistory = false,
                                statusMessage = "Scan complete: ${recognized.blocks.size} blocks$layoutHint, " +
                                    "${text.length} chars in ${recognized.inferenceTimeMs} ms."
                            )
                        }
                        container.hapticFeedbackManager.vibrate(HapticPattern.CONFIRMATION)
                        if (autoReadEnabled) {
                            container.audioPriorityManager.speakDocument(text, bypassMute = false)
                        } else {
                            container.audioPriorityManager.speak(
                                "Scan complete. Found ${recognized.blocks.size} text blocks. Tap Read Aloud to listen.",
                                AssistiveAudioCategory.ASSISTANT_RESPONSE,
                                forceInterrupt = true
                            )
                        }
                    }
                }.onFailure { error ->
                    val msg = "Text recognition failed: ${error.message ?: "Unknown OCR error."}"
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            statusMessage = msg
                        )
                    }
                    container.hapticFeedbackManager.vibrate(HapticPattern.ERROR)
                    container.ttsManager.speak(msg, SpeechPriority.SYSTEM, forceInterrupt = true)
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    fun readAloud() {
        val text = _uiState.value.recognizedText
        if (text.isBlank()) {
            container.audioPriorityManager.speak(
                "No recognized text yet. Capture a document or import an image.",
                AssistiveAudioCategory.ASSISTANT_RESPONSE,
                forceInterrupt = true,
                bypassMute = true
            )
            return
        }
        container.audioPriorityManager.speakDocument(text, bypassMute = true)
    }

    fun pauseReading() {
        container.ttsManager.pauseReading()
    }

    fun resumeReading() {
        container.ttsManager.resumeReading()
    }

    fun stopReading() {
        container.ttsManager.stopReading()
    }

    fun repeatReading() {
        val repeated = container.ttsManager.repeatReading()
        if (!repeated) {
            readAloud()
        }
    }

    fun saveToHistory() {
        val text = _uiState.value.recognizedText
        if (text.isBlank() || _uiState.value.isSavedToHistory) return

        viewModelScope.launch {
            val savedId = container.repository.saveReading(text)
            if (savedId > 0L) {
                _uiState.update { it.copy(isSavedToHistory = true) }
                container.hapticFeedbackManager.vibrate(HapticPattern.CONFIRMATION)
                container.ttsManager.speak(
                    "Saved to reading history.",
                    SpeechPriority.SYSTEM,
                    forceInterrupt = true
                )
            }
        }
    }

    fun toggleTorch(explicitEnabled: Boolean? = null) {
        val currentTorch = (cameraStatus.value as? CameraSessionStatus.Active)?.isTorchEnabled == true
        val target = explicitEnabled ?: !currentTorch
        sharedCameraManager.setTorchEnabled(CAMERA_OWNER_ID, target)
            .onSuccess { enabled ->
                container.ttsManager.speak(
                    text = if (enabled) "Flashlight turned on." else "Flashlight turned off.",
                    priority = SpeechPriority.SYSTEM,
                    forceInterrupt = true
                )
            }
            .onFailure { error ->
                container.ttsManager.speak(
                    text = error.message ?: "Flashlight unavailable.",
                    priority = SpeechPriority.SYSTEM,
                    forceInterrupt = true
                )
            }
    }

    fun speakPermissionMessage(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
        container.ttsManager.speak(message, SpeechPriority.SYSTEM, forceInterrupt = true)
    }

    override fun onCleared() {
        super.onCleared()
        container.ttsManager.stopReading()
        sharedCameraManager.release(CAMERA_OWNER_ID)
        com.blindnavai.app.utilities.TempStorageCleaner.clearTemporaryCaches(container.appContext)
    }
}
