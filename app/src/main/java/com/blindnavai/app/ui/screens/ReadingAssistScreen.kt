package com.blindnavai.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.blindnavai.app.accessibility.accessibleButtonSemantics
import com.blindnavai.app.audio.ReadingPlaybackState
import com.blindnavai.app.camera.CameraMode
import com.blindnavai.app.camera.CameraSessionStatus
import com.blindnavai.app.ui.components.BlindNavTopBar
import com.blindnavai.app.ui.components.CameraPreviewContainer
import com.blindnavai.app.ui.components.StatusBadgeChip
import com.blindnavai.app.ui.components.cardBorderStroke
import com.blindnavai.app.ui.viewmodel.ReadingAssistViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadingAssistScreen(
    mirrorPreview: Boolean,
    preferredCameraIndex: Int = -1,
    viewModel: ReadingAssistViewModel,
    scanSignal: Int,
    galleryImportSignal: Int = 0,
    saveReadingSignal: Int = 0,
    readDocumentSignal: Int = 0,
    torchSignal: Int,
    torchExplicitEnabled: Boolean? = null,
    onConsumeScanSignal: () -> Unit = {},
    onConsumeGalleryImportSignal: () -> Unit = {},
    onConsumeSaveReadingSignal: () -> Unit = {},
    onConsumeReadDocumentSignal: () -> Unit = {},
    onConsumeTorchSignal: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val cameraStatus by viewModel.cameraStatus.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val ttsLanguageStatus by viewModel.ttsLanguageStatus.collectAsStateWithLifecycle()

    val activeStatus = cameraStatus as? CameraSessionStatus.Active
    val isCameraReady = activeStatus?.mode == CameraMode.READING_CAPTURE
    val isTorchEnabled = activeStatus?.isTorchEnabled == true
    val hasFlashUnit = activeStatus?.hasFlashUnit == true

    var pendingVoiceScan by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importAndReadDocument(context, uri)
        }
    }

    LaunchedEffect(scanSignal) {
        if (scanSignal > 0) {
            pendingVoiceScan = true
            onConsumeScanSignal()
        }
    }

    LaunchedEffect(pendingVoiceScan, isCameraReady) {
        if (pendingVoiceScan && isCameraReady) {
            pendingVoiceScan = false
            viewModel.captureAndReadDocument()
        }
    }

    LaunchedEffect(galleryImportSignal) {
        if (galleryImportSignal > 0) {
            onConsumeGalleryImportSignal()
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    LaunchedEffect(saveReadingSignal) {
        if (saveReadingSignal > 0) {
            viewModel.saveToHistory()
            onConsumeSaveReadingSignal()
        }
    }

    LaunchedEffect(readDocumentSignal) {
        if (readDocumentSignal > 0) {
            viewModel.readAloud()
            onConsumeReadDocumentSignal()
        }
    }

    LaunchedEffect(torchSignal) {
        if (torchSignal > 0) {
            viewModel.toggleTorch(torchExplicitEnabled)
            onConsumeTorchSignal()
        }
    }

    Scaffold(
        topBar = { BlindNavTopBar(title = "Reading Assistant", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                border = cardBorderStroke()
            ) {
                CameraPreviewContainer(
                    mirrorPreview = mirrorPreview,
                    preferredCameraIndex = preferredCameraIndex,
                    ownerId = ReadingAssistViewModel.CAMERA_OWNER_ID,
                    mode = CameraMode.READING_CAPTURE,
                    sharedCameraManager = viewModel.sharedCameraManager,
                    cameraEnabled = true,
                    permissionExplanation = "BlindNav AI needs camera access to capture books, documents, and signboards. You can also import an image from gallery below.",
                    onPermissionDeniedAnnouncement = { message ->
                        viewModel.speakPermissionMessage(message)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(196.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { viewModel.captureAndReadDocument() },
                    enabled = isCameraReady && !uiState.isProcessing,
                    modifier = Modifier
                        .weight(1.3f)
                        .heightIn(min = 56.dp)
                        .accessibleButtonSemantics("Capture document image and extract text")
                ) {
                    Icon(Icons.Default.DocumentScanner, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (uiState.isProcessing) "Scanning..." else "Capture & Scan",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !uiState.isProcessing,
                    modifier = Modifier
                        .weight(0.9f)
                        .heightIn(min = 56.dp)
                        .accessibleButtonSemantics("Import image from gallery to read text"),
                    border = cardBorderStroke()
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Gallery", style = MaterialTheme.typography.labelLarge)
                }
            }

            if (uiState.isProcessing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusBadgeChip(
                    label = "Offline OCR: ${uiState.ocrScriptDescription}",
                    icon = Icons.Default.CheckCircle,
                    isAccent = true
                )
                StatusBadgeChip(
                    label = "Voice: ${ttsLanguageStatus.activeLanguageTag.ifBlank { "System Default" }}",
                    icon = Icons.AutoMirrored.Filled.VolumeUp
                )
            }

            // Recognized Text Card (scales dynamically with user & system font sizes)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 280.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.large,
                border = cardBorderStroke(isEmphasized = uiState.recognizedText.isNotBlank())
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = uiState.statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )

                    uiState.qualityWarning?.let { warning ->
                        Text(
                            text = warning,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    val chunkInfo = when (val state = playbackState) {
                        is ReadingPlaybackState.Playing ->
                            "Speaking part ${state.chunkIndex + 1} of ${state.totalChunks}"
                        is ReadingPlaybackState.Paused ->
                            "Paused at part ${state.chunkIndex + 1} of ${state.totalChunks}"
                        is ReadingPlaybackState.Completed ->
                            "Finished reading (${state.totalChunks} parts)"
                        ReadingPlaybackState.Idle -> null
                    }
                    chunkInfo?.let { info ->
                        Text(
                            text = info,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (uiState.recognizedText.isNotBlank()) {
                        SelectionContainer {
                            Text(
                                text = uiState.recognizedText,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    } else {
                        Text(
                            text = "Recognized text will appear here. Camera captures remain temporary until you choose Save to History.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Playback Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (playbackState) {
                    is ReadingPlaybackState.Playing -> {
                        Button(
                            onClick = { viewModel.pauseReading() },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 54.dp)
                                .accessibleButtonSemantics("Pause reading aloud")
                        ) {
                            Icon(Icons.Default.Pause, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pause")
                        }
                    }

                    is ReadingPlaybackState.Paused -> {
                        Button(
                            onClick = { viewModel.resumeReading() },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 54.dp)
                                .accessibleButtonSemantics("Resume reading from paused position")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Resume")
                        }
                    }

                    else -> {
                        Button(
                            onClick = { viewModel.readAloud() },
                            enabled = uiState.recognizedText.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 54.dp)
                                .accessibleButtonSemantics("Read recognized text aloud")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Read Aloud")
                        }
                    }
                }

                OutlinedButton(
                    onClick = { viewModel.stopReading() },
                    enabled = playbackState is ReadingPlaybackState.Playing ||
                        playbackState is ReadingPlaybackState.Paused,
                    modifier = Modifier
                        .heightIn(min = 54.dp)
                        .accessibleButtonSemantics("Stop speech playback"),
                    border = cardBorderStroke()
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Stop")
                }

                OutlinedButton(
                    onClick = { viewModel.repeatReading() },
                    enabled = uiState.recognizedText.isNotBlank(),
                    modifier = Modifier
                        .heightIn(min = 54.dp)
                        .accessibleButtonSemantics("Repeat reading from start"),
                    border = cardBorderStroke()
                ) {
                    Icon(Icons.Default.Replay, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Repeat")
                }
            }

            // Save to History & Torch Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.saveToHistory() },
                    enabled = uiState.recognizedText.isNotBlank() && !uiState.isSavedToHistory,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .accessibleButtonSemantics(
                            if (uiState.isSavedToHistory) "Already saved to reading history" else "Save scanned text to reading history"
                        ),
                    border = cardBorderStroke()
                ) {
                    Icon(
                        imageVector = if (uiState.isSavedToHistory) Icons.Default.BookmarkAdded else Icons.Default.BookmarkBorder,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (uiState.isSavedToHistory) "Saved" else "Save to History")
                }

                OutlinedButton(
                    onClick = { viewModel.toggleTorch() },
                    enabled = hasFlashUnit,
                    modifier = Modifier
                        .heightIn(min = 52.dp)
                        .accessibleButtonSemantics(
                            when {
                                !hasFlashUnit -> "Flashlight unavailable on this device"
                                isTorchEnabled -> "Turn off flashlight"
                                else -> "Turn on flashlight"
                            }
                        ),
                    border = cardBorderStroke()
                ) {
                    Icon(
                        imageVector = if (isTorchEnabled) Icons.Default.FlashlightOff else Icons.Default.FlashlightOn,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isTorchEnabled) "Light Off" else "Light On")
                }
            }
        }
    }
}
