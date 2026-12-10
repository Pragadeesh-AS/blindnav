package com.blindnavai.app.ui.screens

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.blindnavai.app.camera.CameraMode
import com.blindnavai.app.camera.CameraSessionStatus
import com.blindnavai.app.ml.DepthPreviewState
import com.blindnavai.app.navigation.CameraHealthState
import com.blindnavai.app.ui.components.CameraPreviewContainer
import com.blindnavai.app.ui.components.DetectionOverlayCanvas
import com.blindnavai.app.ui.viewmodel.NavigationAssistViewModel

@Composable
fun NavigationAssistScreen(
    mirrorPreview: Boolean,
    preferredCameraIndex: Int = -1,
    viewModel: NavigationAssistViewModel,
    startNavSignal: Int,
    stopNavSignal: Int,
    repeatObstacleSignal: Int = 0,
    torchSignal: Int,
    torchExplicitEnabled: Boolean? = null,
    onConsumeStartNavSignal: () -> Unit = {},
    onConsumeStopNavSignal: () -> Unit = {},
    onConsumeRepeatObstacleSignal: () -> Unit = {},
    onConsumeTorchSignal: () -> Unit = {},
    handsFreeEnabled: Boolean,
    onVoicePermissionChanged: () -> Unit,
    onOpenHome: () -> Unit,
    onVoiceCommand: () -> Unit
) {
    val spokenCaption by viewModel.spokenCaption.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val cameraStatus by viewModel.cameraStatus.collectAsStateWithLifecycle()
    val depthPreview by viewModel.depthPreviewState.collectAsStateWithLifecycle()
    val activeStatus = cameraStatus as? CameraSessionStatus.Active
    var menuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(startNavSignal) {
        if (startNavSignal > 0) {
            viewModel.startNavigation()
            onConsumeStartNavSignal()
        }
    }

    LaunchedEffect(stopNavSignal) {
        if (stopNavSignal > 0) {
            viewModel.stopNavigation()
            onConsumeStopNavSignal()
        }
    }

    LaunchedEffect(repeatObstacleSignal) {
        if (repeatObstacleSignal > 0) {
            viewModel.repeatLastAnnouncement()
            onConsumeRepeatObstacleSignal()
        }
    }

    LaunchedEffect(torchSignal) {
        if (torchSignal > 0) {
            viewModel.toggleTorch(torchExplicitEnabled)
            onConsumeTorchSignal()
        }
    }

    val window = (LocalContext.current as? Activity)?.window
    DisposableEffect(window) {
        val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val previousBehavior = bars?.systemBarsBehavior
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars?.show(WindowInsetsCompat.Type.systemBars())
            if (previousBehavior != null) bars.systemBarsBehavior = previousBehavior
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraPreviewContainer(
            modifier = Modifier.fillMaxSize(),
            requestAudioPermission = handsFreeEnabled,
            onVoicePermissionChanged = onVoicePermissionChanged,
            mirrorPreview = mirrorPreview,
            preferredCameraIndex = preferredCameraIndex,
            ownerId = NavigationAssistViewModel.CAMERA_OWNER_ID,
            mode = CameraMode.NAVIGATION_ANALYSIS,
            sharedCameraManager = viewModel.sharedCameraManager,
            cameraEnabled = uiState.isScanningActive,
            permissionExplanation = "Allow camera access for live object detection.",
            canProcessAnalysisFrame = viewModel::canProcessNextFrame,
            onAnalysisFrame = viewModel::onFrameAvailable,
            onPermissionDeniedAnnouncement = viewModel::speakMessage
        ) {
            if (!uiState.isPredictionStale) {
                DetectionOverlayCanvas(
                    mirrored = mirrorPreview,
                    obstacles = uiState.obstacles,
                    sourceWidth = uiState.sourceImageWidth,
                    sourceHeight = uiState.sourceImageHeight
                )
            }
        }

        Box(Modifier.align(Alignment.TopStart).padding(4.dp)) {
            FilledIconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.Menu, contentDescription = "Detection menu")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DetectionMenuItem("Home", { menuOpen = false }, onOpenHome)
                DetectionMenuItem("Voice command", { menuOpen = false }, onVoiceCommand)
                DetectionMenuItem(if (uiState.isScanningActive) "Pause detection" else "Resume detection",
                    { menuOpen = false }, viewModel::toggleScanning)
                DetectionMenuItem(if (uiState.isMuted) "Unmute alerts" else "Mute alerts",
                    { menuOpen = false }, viewModel::toggleMute)
                DetectionMenuItem("Repeat last alert", { menuOpen = false }, viewModel::repeatLastAnnouncement)
                DetectionMenuItem(
                    if (depthPreview.enabled) "Hide relative depth" else "Show relative depth",
                    { menuOpen = false },
                    viewModel::toggleDepthPreview
                )
                if (activeStatus?.hasFlashUnit == true) {
                    DetectionMenuItem(if (activeStatus.isTorchEnabled) "Flashlight off" else "Flashlight on",
                        { menuOpen = false }) { viewModel.toggleTorch() }
                }
            }
        }

        if (depthPreview.enabled && uiState.isScanningActive && activeStatus != null) {
            RelativeDepthPanel(
                state = depthPreview,
                mirrored = mirrorPreview,
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
            )
        }

        if (spokenCaption != null || (activeStatus != null && uiState.isScanningActive)) {
            val caption = spokenCaption ?: when {
                uiState.errorMessage != null -> uiState.errorMessage.orEmpty()
                uiState.isPredictionStale -> "Waiting for a fresh camera frame"
                uiState.cameraHealth != CameraHealthState.OK -> uiState.primaryAlertText
                uiState.obstacles.isNotEmpty() -> uiState.primaryAlertText
                uiState.lastFrameTimestampMs == 0L -> "Looking for objects..."
                else -> "No objects detected"
            }
            Text(
                text = caption,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.78f))
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun RelativeDepthPanel(state: DepthPreviewState, mirrored: Boolean, modifier: Modifier) {
    Column(
        modifier = modifier.background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            .padding(8.dp)
    ) {
        Text("Relative depth", color = Color.White, style = MaterialTheme.typography.labelLarge)
        val frame = state.frame
        if (frame != null) {
            Image(
                bitmap = remember(frame.bitmap) { frame.bitmap.asImageBitmap() },
                contentDescription = "Estimated relative depth map",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.padding(vertical = 4.dp)
                    .sizeIn(maxWidth = 152.dp, maxHeight = 160.dp)
                    .aspectRatio(frame.sourceAspectRatio)
                    .graphicsLayer { scaleX = if (mirrored) -1f else 1f }
            )
        }
        Text(
            text = when {
                state.failed -> "Preview unavailable"
                frame == null -> "Waiting for a usable frame…"
                else -> "Brighter = nearer"
            },
            color = Color.White,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun DetectionMenuItem(label: String, dismiss: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = { dismiss(); action() })
}
