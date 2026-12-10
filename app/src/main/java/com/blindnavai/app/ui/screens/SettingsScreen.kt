package com.blindnavai.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.blindnavai.app.accessibility.HapticIntensity
import com.blindnavai.app.accessibility.accessibleButtonSemantics
import com.blindnavai.app.data.local.TextSizePreference
import com.blindnavai.app.navigation.HapticTriggerMode
import com.blindnavai.app.ui.components.BlindNavTopBar
import com.blindnavai.app.ui.components.SafetyDisclaimerBanner
import com.blindnavai.app.ui.components.cardBorderStroke
import com.blindnavai.app.ui.viewmodel.SettingsViewModel
import com.blindnavai.app.utilities.SafetyConstants

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onReplayOnboarding: () -> Unit,
    onOpenOfflineReadiness: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val ttsStatus by viewModel.ttsLanguageStatus.collectAsStateWithLifecycle()
    val availableLocales by viewModel.availableTtsLocales.collectAsStateWithLifecycle()
    val availableCameras by viewModel.availableCameras.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    var contactName by remember { mutableStateOf("") }
    var contactPhone by remember { mutableStateOf("") }
    var showClearDataDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshTtsVoices()
        viewModel.refreshAvailableCameras()
    }

    LaunchedEffect(prefs.emergencyContactName, prefs.emergencyContactNumber) {
        contactName = prefs.emergencyContactName
        contactPhone = prefs.emergencyContactNumber
    }

    if (showClearDataDialog) {
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            title = { Text("Clear All Local Data?") },
            text = {
                Text(
                    "This deletes all saved reading history, saved destinations, obstacle logs, " +
                        "emergency contacts, settings, and temporary image caches stored on this device."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDataDialog = false
                        viewModel.clearAllLocalData(context)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete All Data")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showClearDataDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = { BlindNavTopBar(title = "Settings", onBack = onBack) },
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
            SafetyDisclaimerBanner()

            // Speech Output Settings
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                border = cardBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Voice & Speech Output",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )

                    val rateLabel = "${"%.2f".format(prefs.speechRate)}x"
                    Text(
                        text = "Speech Rate: $rateLabel",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = prefs.speechRate,
                        onValueChange = { viewModel.setSpeechRate(it) },
                        valueRange = SafetyConstants.MIN_SPEECH_RATE..SafetyConstants.MAX_SPEECH_RATE,
                        modifier = Modifier.semantics {
                            contentDescription = "Speech rate multiplier"
                            stateDescription = rateLabel
                        }
                    )

                    val pitchLabel = "%.2f".format(prefs.speechPitch)
                    Text(
                        text = "Speech Pitch: $pitchLabel",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = prefs.speechPitch,
                        onValueChange = { viewModel.setSpeechPitch(it) },
                        valueRange = 0.7f..1.5f,
                        modifier = Modifier.semantics {
                            contentDescription = "Speech pitch"
                            stateDescription = pitchLabel
                        }
                    )

                    Text(
                        text = "TTS Voice Language",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = ttsStatus.statusDetail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (availableLocales.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            availableLocales.take(8).forEach { option ->
                                val selected = prefs.ttsLanguageTag == option.languageTag
                                val offlineBadge = if (option.isOfflineVoiceInstalled) " (Offline)" else ""
                                OutlinedButton(
                                    onClick = {
                                        viewModel.setTtsLanguageTag(option.languageTag, option.displayName)
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .accessibleButtonSemantics("Select TTS language ${option.displayName}"),
                                    colors = if (selected) {
                                        ButtonDefaults.outlinedButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        ButtonDefaults.outlinedButtonColors()
                                    }
                                ) {
                                    Text("${option.displayName}$offlineBadge")
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { viewModel.testSpeechSettings() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .accessibleButtonSemantics("Test speech output")
                    ) {
                        Text("Test Speech Output", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Detection & Haptic Settings
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                border = cardBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Detection & Alerts",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )

                    val thresholdLabel = "${(prefs.obstacleConfidenceThreshold * 100).toInt()} percent"
                    Text(
                        text = "Obstacle Confidence Threshold: ${(prefs.obstacleConfidenceThreshold * 100).toInt()}%",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = prefs.obstacleConfidenceThreshold,
                        onValueChange = { viewModel.setObstacleThreshold(it) },
                        valueRange = 0.25f..0.85f,
                        modifier = Modifier.semantics {
                            contentDescription = "Obstacle detection confidence threshold"
                            stateDescription = thresholdLabel
                        }
                    )

                    val cooldownLabel = "${"%.1f".format(prefs.announceCooldownMs / 1000f)} seconds"
                    Text(
                        text = "Alert Cooldown: $cooldownLabel",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = prefs.announceCooldownMs.toFloat(),
                        onValueChange = { viewModel.setAnnounceCooldownMs(it.toLong()) },
                        valueRange = 1000f..6000f,
                        modifier = Modifier.semantics {
                            contentDescription = "Obstacle announcement repeat cooldown"
                            stateDescription = cooldownLabel
                        }
                    )
                }
            }

            SettingToggleRow(
                title = "Automatic Obstacle Announcements",
                subtitle = "Speak obstacle alerts automatically during live detection",
                checked = prefs.autoAnnounceObstacles,
                onCheckedChange = { viewModel.setAutoAnnounce(it) }
            )

            SettingToggleRow(
                title = "Auto-Read After Text Scan",
                subtitle = "Automatically read recognized text aloud when OCR completes",
                checked = prefs.autoReadScannedText,
                onCheckedChange = { viewModel.setAutoReadScannedText(it) }
            )

            SettingToggleRow(
                title = "Optional GPU Acceleration",
                subtitle = "Use CPU by default; try GPU delegate when supported by device",
                checked = prefs.useHardwareAcceleration,
                onCheckedChange = { viewModel.setUseHardwareAcceleration(it) }
            )

            SettingToggleRow(
                title = "Haptic Vibration Alerts",
                subtitle = "Vibrate when obstacles or voice cues trigger",
                checked = prefs.hapticFeedbackEnabled,
                onCheckedChange = { viewModel.setHapticEnabled(it) }
            )

            if (prefs.hapticFeedbackEnabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    border = cardBorderStroke()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Vibration Intensity: ${prefs.hapticIntensity.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HapticIntensity.entries.forEach { level ->
                                val selected = prefs.hapticIntensity == level
                                OutlinedButton(
                                    onClick = { viewModel.setHapticIntensity(level) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .accessibleButtonSemantics("Set vibration intensity ${level.displayName}"),
                                    colors = if (selected) {
                                        ButtonDefaults.outlinedButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        ButtonDefaults.outlinedButtonColors()
                                    }
                                ) {
                                    Text(level.displayName)
                                }
                            }
                        }

                        Text(
                            text = "Vibration Trigger",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val triggerOptions = listOf(
                            HapticTriggerMode.ALL_DETECTIONS to "All Detections",
                            HapticTriggerMode.PROMINENT_ONLY to "Prominent Ahead"
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            triggerOptions.forEach { (mode, label) ->
                                val selected = prefs.hapticTriggerMode == mode
                                OutlinedButton(
                                    onClick = { viewModel.setHapticTriggerMode(mode) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .accessibleButtonSemantics("Set vibration trigger $label"),
                                    colors = if (selected) {
                                        ButtonDefaults.outlinedButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        ButtonDefaults.outlinedButtonColors()
                                    }
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }
                }
            }

            SettingToggleRow(
                title = "Hands-free voice commands",
                subtitle = "While BlindNav is open, say 'open settings' or 'scan text'. Say 'Hey BlindNav' for other commands.",
                checked = prefs.wakeWordEnabled,
                onCheckedChange = { viewModel.setWakeWordEnabled(it) }
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                border = cardBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val selectedCameraLabel = if (prefs.preferredCameraIndex < 0) {
                        "Auto (Rear first)"
                    } else {
                        availableCameras.firstOrNull { it.index == prefs.preferredCameraIndex }?.label
                            ?: "Camera ${prefs.preferredCameraIndex + 1}"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Camera Selection: $selectedCameraLabel",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { heading() }
                        )
                        OutlinedButton(
                            onClick = { viewModel.refreshAvailableCameras() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .accessibleButtonSemantics("Refresh available cameras")
                        ) {
                            Text("Refresh")
                        }
                    }
                    Text(
                        text = if (availableCameras.isEmpty()) {
                            "No cameras detected yet. Tap Refresh or connect a camera."
                        } else {
                            "Detected ${availableCameras.size} camera(s). Auto tries Rear first and falls back automatically."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isAutoSelected = prefs.preferredCameraIndex < 0
                        if (isAutoSelected) {
                            Button(
                                onClick = { viewModel.setPreferredCameraIndex(-1, "Auto (Rear first)") },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .accessibleButtonSemantics("Auto camera selection, selected")
                            ) {
                                Text("Auto")
                            }
                        } else {
                            OutlinedButton(
                                onClick = { viewModel.setPreferredCameraIndex(-1, "Auto (Rear first)") },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .accessibleButtonSemantics("Select Auto camera selection")
                            ) {
                                Text("Auto")
                            }
                        }

                        availableCameras.forEach { cam ->
                            val selected = prefs.preferredCameraIndex == cam.index
                            if (selected) {
                                Button(
                                    onClick = { viewModel.setPreferredCameraIndex(cam.index, cam.label) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .accessibleButtonSemantics("${cam.label}, selected")
                                ) {
                                    Text(cam.label)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { viewModel.setPreferredCameraIndex(cam.index, cam.label) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .accessibleButtonSemantics("Select ${cam.label}")
                                ) {
                                    Text(cam.label)
                                }
                            }
                        }
                    }
                }
            }

            SettingToggleRow(
                title = "Mirror camera preview",
                subtitle = "Flip the live view left to right. Scanned text and spoken directions stay unchanged.",
                checked = prefs.mirrorCameraPreview,
                onCheckedChange = viewModel::setMirrorCameraPreview
            )

            SettingToggleRow(
                title = "Dedicated High-Contrast Mode",
                subtitle = "Override Light/Dark theme with pure black background and high-contrast borders",
                checked = prefs.highContrastMode,
                onCheckedChange = { viewModel.setHighContrastDark(it) }
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                border = cardBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Text Size Preference: ${prefs.textSizePreference.displayName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextSizePreference.entries.forEach { sizePref ->
                            val selected = prefs.textSizePreference == sizePref
                            OutlinedButton(
                                onClick = { viewModel.setTextSizePreference(sizePref) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .accessibleButtonSemantics("Set text size ${sizePref.displayName}"),
                                colors = if (selected) {
                                    ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    ButtonDefaults.outlinedButtonColors()
                                }
                            ) {
                                Text(sizePref.displayName)
                            }
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                border = cardBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Trusted Emergency Contact (Local)",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )
                    OutlinedTextField(
                        value = contactName,
                        onValueChange = { contactName = it },
                        label = { Text("Contact Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contactPhone,
                        onValueChange = { contactPhone = it },
                        label = { Text("Phone Number") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { viewModel.saveEmergencyContact(contactName, contactPhone) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .accessibleButtonSemantics("Save emergency contact")
                    ) {
                        Text("Save Emergency Contact", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            if (statusMessage != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    border = cardBorderStroke()
                ) {
                    Text(
                        text = statusMessage ?: "",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(12.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                border = cardBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Offline Readiness, Privacy & Local Data",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() }
                    )
                    OutlinedButton(
                        onClick = onOpenOfflineReadiness,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .accessibleButtonSemantics("Check offline readiness and installed models"),
                        border = cardBorderStroke()
                    ) {
                        Text("Check Offline Readiness")
                    }
                    OutlinedButton(
                        onClick = onOpenPrivacy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .accessibleButtonSemantics("Open privacy and local data information"),
                        border = cardBorderStroke()
                    ) {
                        Text("Privacy & Local Data Information")
                    }
                    OutlinedButton(
                        onClick = { showClearDataDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .accessibleButtonSemantics("Clear all locally stored application data"),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
                    ) {
                        Text(
                            "Clear All Locally Stored Data",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = { viewModel.resetOnboarding(onReplayOnboarding) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .accessibleButtonSemantics("View first-launch onboarding again"),
                border = cardBorderStroke()
            ) {
                Text("View First-Launch Onboarding", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = cardBorderStroke()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(
                    value = checked,
                    role = Role.Switch,
                    onValueChange = onCheckedChange
                )
                .semantics(mergeDescendants = true) {}
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
    }
}
