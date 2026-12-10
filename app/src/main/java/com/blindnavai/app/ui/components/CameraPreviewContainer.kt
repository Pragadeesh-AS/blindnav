package com.blindnavai.app.ui.components

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.blindnavai.app.accessibility.accessibleButtonSemantics
import com.blindnavai.app.camera.CameraMode
import com.blindnavai.app.camera.CameraSessionStatus
import com.blindnavai.app.camera.SharedCameraManager
import com.blindnavai.app.utilities.PermissionEvaluator
import com.blindnavai.app.utilities.PermissionHelper
import com.blindnavai.app.utilities.PermissionStatus

/**
 * Reusable CameraX viewport host shared between Navigation Assistant and Reading Assistant.
 * Handles runtime permission explanations, lifecycle binding/release, aspect ratio,
 * unavailable camera states, and exclusive session ownership via [SharedCameraManager].
 */
@Composable
fun CameraPreviewContainer(
    ownerId: String,
    mode: CameraMode,
    sharedCameraManager: SharedCameraManager,
    cameraEnabled: Boolean,
    mirrorPreview: Boolean,
    preferredCameraIndex: Int = -1,
    permissionExplanation: String,
    modifier: Modifier = Modifier,
    requestAudioPermission: Boolean = false,
    onVoicePermissionChanged: () -> Unit = {},
    canProcessAnalysisFrame: (() -> Boolean)? = null,
    onAnalysisFrame: ((Bitmap) -> Unit)? = null,
    onPermissionDeniedAnnouncement: (String) -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sessionStatus by sharedCameraManager.sessionStatus.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(PermissionHelper.hasCameraPermission(context))
    }
    var hasRequestedOnce by rememberSaveable { mutableStateOf(false) }
    var cameraIndex by rememberSaveable {
        mutableIntStateOf(if (preferredCameraIndex >= 0) preferredCameraIndex else 0)
    }
    LaunchedEffect(preferredCameraIndex) {
        if (preferredCameraIndex >= 0) {
            cameraIndex = preferredCameraIndex
        }
    }
    var bindNonce by remember { mutableIntStateOf(0) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (Manifest.permission.RECORD_AUDIO in results) onVoicePermissionChanged()
        val granted = PermissionHelper.hasCameraPermission(context)
        hasRequestedOnce = true
        hasCameraPermission = granted
        if (granted) {
            bindNonce += 1
        } else {
            val status = PermissionEvaluator.evaluate(
                isGranted = false,
                hasRequestedBefore = true,
                shouldShowRationale = PermissionHelper.shouldShowRationale(
                    context,
                    Manifest.permission.CAMERA
                )
            )
            val msg = if (status == PermissionStatus.PERMANENTLY_DENIED) {
                "Camera permission was denied. Open App Settings to enable camera access."
            } else {
                permissionExplanation
            }
            onPermissionDeniedAnnouncement(msg)
        }
    }

    val permissionStatus = PermissionEvaluator.evaluate(
        isGranted = hasCameraPermission,
        hasRequestedBefore = hasRequestedOnce,
        shouldShowRationale = PermissionHelper.shouldShowRationale(
            context,
            Manifest.permission.CAMERA
        )
    )

    LaunchedEffect(requestAudioPermission) {
        val missingPermissions = buildList {
            if (!hasCameraPermission) add(Manifest.permission.CAMERA)
            if (requestAudioPermission && !PermissionHelper.hasAudioPermission(context)) {
                add(Manifest.permission.RECORD_AUDIO)
            }
        }
        if (missingPermissions.isNotEmpty() && !hasRequestedOnce) {
            permissionLauncher.launch(missingPermissions.toTypedArray())
        }
    }

    DisposableEffect(lifecycleOwner, ownerId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val refreshedPermission = PermissionHelper.hasCameraPermission(context)
                    hasCameraPermission = refreshedPermission
                    if (refreshedPermission && cameraEnabled) {
                        bindNonce += 1
                    }
                }

                Lifecycle.Event.ON_STOP -> {
                    sharedCameraManager.release(ownerId)
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            sharedCameraManager.release(ownerId)
        }
    }

    LaunchedEffect(hasCameraPermission, cameraEnabled, bindNonce, mode, previewViewRef, cameraIndex) {
        val previewView = previewViewRef ?: return@LaunchedEffect
        if (hasCameraPermission && cameraEnabled) {
            sharedCameraManager.bindSession(
                ownerId = ownerId,
                mode = mode,
                lifecycleOwner = lifecycleOwner,
                previewView = previewView,
                requestedCameraIndex = cameraIndex,
                canProcessAnalysisFrame = canProcessAnalysisFrame,
                onAnalysisFrame = onAnalysisFrame
            )
        } else {
            sharedCameraManager.release(ownerId)
        }
    }

    if (!hasCameraPermission) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = permissionExplanation,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (permissionStatus == PermissionStatus.PERMANENTLY_DENIED) {
                    Text(
                        text = "Camera permission is currently blocked in system settings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { PermissionHelper.openAppSettings(context) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .accessibleButtonSemantics("Open App Settings to grant camera permission")
                    ) {
                        Text("Open App Settings", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Button(
                        onClick = { permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .accessibleButtonSemantics("Grant camera permission")
                    ) {
                        Text("Grant Camera Permission", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        return
    }

    if (!cameraEnabled) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Camera is paused and resources are released.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    when (val status = sessionStatus) {
        is CameraSessionStatus.Unavailable -> {
            CameraErrorFallback(
                message = status.reason,
                onRetry = { bindNonce += 1 },
                modifier = modifier
            )
        }

        is CameraSessionStatus.Error -> {
            CameraErrorFallback(
                message = status.message,
                onRetry = { bindNonce += 1 },
                modifier = modifier
            )
        }

        else -> {
            val active = status as? CameraSessionStatus.Active
            val cameraLabel = when (active?.lensFacing) {
                CameraSelector.LENS_FACING_FRONT -> "Front camera"
                CameraSelector.LENS_FACING_BACK -> "Rear camera"
                else -> "Camera"
            }
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .background(Color(0xFF141414))
                    .semantics { contentDescription = "Live ${cameraLabel.lowercase()} preview" },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = if (mode == CameraMode.NAVIGATION_ANALYSIS) Modifier.fillMaxSize()
                    else Modifier.fillMaxSize().aspectRatio(3f / 4f, matchHeightConstraintsFirst = true)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                scaleType = if (mode == CameraMode.NAVIGATION_ANALYSIS) PreviewView.ScaleType.FILL_CENTER
                                else PreviewView.ScaleType.FIT_CENTER
                                previewViewRef = this
                            }
                        },
                        update = { view ->
                            // PreviewView already mirrors the front camera.
                            val frontFacing = active?.lensFacing == CameraSelector.LENS_FACING_FRONT
                            view.scaleX = if (mirrorPreview != frontFacing) -1f else 1f
                            if (previewViewRef !== view) {
                                previewViewRef = view
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    overlay()

                    if (status is CameraSessionStatus.Initializing) {
                        Surface(
                            modifier = Modifier.align(Alignment.Center),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Starting camera...",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
                if (active != null && active.cameraCount > 1) {
                    Button(
                        onClick = { cameraIndex = (active.cameraIndex + 1) % active.cameraCount },
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                    ) {
                        Text("Switch camera ($cameraLabel)")
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraErrorFallback(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .accessibleButtonSemantics("Retry starting camera"),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text("Retry Camera", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
