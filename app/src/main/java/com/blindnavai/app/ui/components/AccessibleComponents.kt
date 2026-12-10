package com.blindnavai.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blindnavai.app.accessibility.accessibleButtonSemantics
import com.blindnavai.app.audio.GlobalAssistantState
import com.blindnavai.app.audio.SpeechRecognitionCapability
import com.blindnavai.app.audio.VoiceListeningState
import com.blindnavai.app.audio.WakeWordState
import com.blindnavai.app.ml.DetectedObstacle
import com.blindnavai.app.ml.HazardUrgency
import com.blindnavai.app.ml.OverlayCoordinateMapper
import com.blindnavai.app.navigation.BlindNavRoute
import com.blindnavai.app.ui.theme.LocalHighContrastMode
import com.blindnavai.app.utilities.SafetyConstants

@Composable
fun cardBorderStroke(isEmphasized: Boolean = false): BorderStroke {
    val highContrast = LocalHighContrastMode.current
    val width: Dp = when {
        highContrast -> 2.dp
        isEmphasized -> 1.5.dp
        else -> 1.dp
    }
    val color = when {
        highContrast -> MaterialTheme.colorScheme.outline
        isEmphasized -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    return BorderStroke(width, color)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlindNavTopBar(
    title: String,
    onBack: (() -> Unit)? = null
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .accessibleButtonSemantics("Navigate back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Navigate back"
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
            navigationIconContentColor = MaterialTheme.colorScheme.onBackground
        )
    )
}

@Composable
fun StatusBadgeChip(
    label: String,
    icon: ImageVector,
    isAccent: Boolean = false,
    isError: Boolean = false,
    modifier: Modifier = Modifier
) {
    val container = when {
        isError -> MaterialTheme.colorScheme.errorContainer
        isAccent -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val content = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        isAccent -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = modifier,
        color = container,
        shape = RoundedCornerShape(50),
        border = if (LocalHighContrastMode.current) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
        } else {
            null
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = content,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun SafetyDisclaimerBanner(
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "Safety reminder: ${SafetyConstants.SHORT_DISCLAIMER}"
            },
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        border = cardBorderStroke()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = SafetyConstants.SHORT_DISCLAIMER,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun AssistantWaveformIndicator(
    isListening: Boolean,
    isSpeaking: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val active = isListening || isSpeaking
    val barFactors = if (active && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "assistant_waveform")
        val phaseA by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 480, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "barA"
        )
        val phaseB by transition.animateFloat(
            initialValue = 0.85f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 390, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "barB"
        )
        val phaseC by transition.animateFloat(
            initialValue = 0.40f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 540, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "barC"
        )
        listOf(phaseA, phaseC, phaseB, phaseA, phaseC)
    } else if (active) {
        // Static high-clarity pattern when Reduced Motion is active
        listOf(0.55f, 0.90f, 0.70f, 0.90f, 0.55f)
    } else {
        listOf(0.28f, 0.42f, 0.55f, 0.42f, 0.28f)
    }

    val barColor = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }

    Row(
        modifier = modifier
            .height(26.dp)
            .semantics {
                contentDescription = when {
                    isListening -> "Microphone listening audio indicator"
                    isSpeaking -> "Assistant speaking audio indicator"
                    else -> "Voice assistant standby indicator"
                }
            },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        barFactors.forEach { factor ->
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height((24.dp * factor).coerceAtLeast(6.dp))
                    .clip(RoundedCornerShape(50))
                    .background(barColor)
            )
        }
    }
}

private data class BottomNavTab(
    val route: BlindNavRoute,
    val label: String,
    val icon: ImageVector,
    val semanticsLabel: String
)

private val PrimaryBottomNavTabs = listOf(
    BottomNavTab(BlindNavRoute.Home, "Home", Icons.Default.Home, "Home dashboard"),
    BottomNavTab(BlindNavRoute.Navigate, "Detect", Icons.Default.Visibility, "Live object detection"),
    BottomNavTab(BlindNavRoute.Read, "Read", Icons.Default.DocumentScanner, "Reading assistant"),
    BottomNavTab(BlindNavRoute.Places, "Map", Icons.Default.Explore, "Map directions and compass"),
    BottomNavTab(BlindNavRoute.Settings, "Settings", Icons.Default.Settings, "App settings")
)

@Composable
fun BlindNavBottomNavBar(
    currentRoute: String?,
    onNavigate: (BlindNavRoute) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            PrimaryBottomNavTabs.forEach { tab ->
                val selected = currentRoute == tab.route.route
                NavigationBarItem(
                    selected = selected,
                    onClick = { onNavigate(tab.route) },
                    icon = {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    label = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.accessibleButtonSemantics(tab.semanticsLabel)
                )
            }
        }
    }
}

@Composable
fun AccessiblePrimaryAction(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp)
            .accessibleButtonSemantics("$title. $subtitle"),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(30.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
fun AccessibleSecondaryAction(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .accessibleButtonSemantics("$title. $subtitle"),
        shape = MaterialTheme.shapes.medium,
        border = cardBorderStroke(),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun EmergencyActionButton(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .accessibleButtonSemantics("Emergency: $title. $subtitle"),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
fun PermissionNoticeBlock(
    message: String,
    actionLabel: String,
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        border = cardBorderStroke()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Button(
                onClick = onRequestPermission,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .accessibleButtonSemantics(actionLabel)
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun VoiceControlBar(
    listeningState: VoiceListeningState,
    isSpeaking: Boolean,
    onStartVoiceCommand: () -> Unit,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusText = when (listeningState) {
        VoiceListeningState.Idle -> "Push-to-talk ready. Tap Speak Command."
        VoiceListeningState.PreparingMic -> "Stopping speech and preparing microphone..."
        VoiceListeningState.Listening -> "Listening now... speak a command."
        is VoiceListeningState.Result -> "Heard: ${listeningState.transcript}"
        is VoiceListeningState.Error -> listeningState.message
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        border = cardBorderStroke()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onStartVoiceCommand,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .accessibleButtonSemantics("Speak voice command")
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when (listeningState) {
                            VoiceListeningState.PreparingMic -> "Preparing..."
                            VoiceListeningState.Listening -> "Listening..."
                            else -> "Speak Command"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onStopSpeaking,
                    enabled = isSpeaking,
                    modifier = Modifier
                        .sizeIn(minWidth = 88.dp, minHeight = 52.dp)
                        .accessibleButtonSemantics("Stop speech output"),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Quiet", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun GlobalVoiceControlBar(
    assistantState: GlobalAssistantState,
    wakeWordState: WakeWordState,
    speechCapability: SpeechRecognitionCapability,
    isSpeaking: Boolean,
    onMicrophoneClick: () -> Unit,
    onStopListening: () -> Unit,
    onStopSpeaking: () -> Unit,
    onConfirmPrompt: () -> Unit,
    onDenyPrompt: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isListening = assistantState is GlobalAssistantState.Listening
    val isProcessing = assistantState is GlobalAssistantState.Processing
    val isSpeakingState = isSpeaking || assistantState is GlobalAssistantState.Speaking
    val isErrorState = assistantState is GlobalAssistantState.Error ||
        assistantState is GlobalAssistantState.MicrophoneUnavailable

    val statusIcon: ImageVector
    val statusBadge: String
    val statusDetail: String
    val promptBanner: String?

    when (assistantState) {
        is GlobalAssistantState.Ready -> {
            statusIcon = Icons.Default.CheckCircle
            statusBadge = if (assistantState.wakeWordActive) {
                "Voice Ready • \"Hey BlindNav\""
            } else {
                "Voice Ready"
            }
            statusDetail = if (speechCapability == SpeechRecognitionCapability.ONLINE_FALLBACK) {
                "${assistantState.statusDetail} (Network recognizer fallback)"
            } else {
                assistantState.statusDetail
            }
            promptBanner = assistantState.promptBanner
        }

        is GlobalAssistantState.Listening -> {
            statusIcon = Icons.Default.GraphicEq
            statusBadge = "Listening"
            statusDetail = when {
                assistantState.partialTranscript.isNotBlank() ->
                    "Hearing: \"${assistantState.partialTranscript}\""
                !assistantState.promptHint.isNullOrBlank() ->
                    assistantState.promptHint
                else -> "Speak your command now..."
            }
            promptBanner = assistantState.promptHint
        }

        is GlobalAssistantState.Processing -> {
            statusIcon = Icons.Default.GraphicEq
            statusBadge = "Processing"
            statusDetail = "Heard: \"${assistantState.transcript}\""
            promptBanner = null
        }

        is GlobalAssistantState.Speaking -> {
            statusIcon = Icons.AutoMirrored.Filled.VolumeUp
            statusBadge = "Speaking"
            statusDetail = assistantState.message
            promptBanner = assistantState.promptBanner
        }

        is GlobalAssistantState.Error -> {
            statusIcon = Icons.Default.ErrorOutline
            statusBadge = "Voice Retry Available"
            statusDetail = assistantState.message
            promptBanner = assistantState.promptBanner
        }

        is GlobalAssistantState.MicrophoneUnavailable -> {
            statusIcon = Icons.Default.MicOff
            statusBadge = "Microphone Unavailable"
            statusDetail = assistantState.reason
            promptBanner = null
        }
    }

    val liveMode = if (isErrorState) LiveRegionMode.Assertive else LiveRegionMode.Polite

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = liveMode },
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = if (LocalHighContrastMode.current) 2.dp else 1.dp,
            color = if (isErrorState) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = null,
                    tint = if (isErrorState) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = statusBadge,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isErrorState) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (wakeWordState is WakeWordState.Unavailable) {
                    Text(
                        text = "Button mic active",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = statusDetail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (promptBanner != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onConfirmPrompt,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .accessibleButtonSemantics("Confirm: Yes")
                    ) {
                        Text("Yes / Confirm", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onDenyPrompt,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .accessibleButtonSemantics("Cancel: No"),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text("No / Cancel", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = if (isListening) onStopListening else onMicrophoneClick,
                    enabled = !isProcessing,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .accessibleButtonSemantics(
                            when {
                                isListening -> "Stop listening"
                                isErrorState -> "Try microphone again"
                                else -> "Global voice assistant microphone"
                            }
                        )
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            isListening -> "Stop Listening"
                            isProcessing -> "Processing..."
                            isErrorState -> "Try Again"
                            else -> "Voice Assistant"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onStopSpeaking,
                    enabled = isSpeakingState,
                    modifier = Modifier
                        .sizeIn(minWidth = 92.dp, minHeight = 50.dp)
                        .accessibleButtonSemantics("Stop assistant speech"),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Quiet", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun DetectionOverlayCanvas(
    mirrored: Boolean = false,
    obstacles: List<DetectedObstacle>,
    sourceWidth: Int,
    sourceHeight: Int,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()

    Canvas(modifier = modifier.fillMaxSize()) {
        for (obstacle in obstacles) {
            val boxColor = when (obstacle.urgency) {
                HazardUrgency.IMMEDIATE -> Color(0xFFE65100)
                HazardUrgency.NEAR -> Color(0xFFFFFFFF)
                HazardUrgency.FAR -> Color(0xFF90CAF9)
            }
            val mapped = OverlayCoordinateMapper.mapNormalizedBoxToFitCenterCanvas(
                box = if (mirrored) obstacle.box.copy(
                    left = 1f - obstacle.box.right, right = 1f - obstacle.box.left
                ) else obstacle.box,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                canvasWidth = size.width,
                canvasHeight = size.height,
                fillCenter = true
            )

            drawRect(
                color = boxColor,
                topLeft = Offset(mapped.left, mapped.top),
                size = Size(mapped.width, mapped.height),
                style = Stroke(width = 6f)
            )

            val labelText = "${obstacle.label} ${(obstacle.confidence * 100).toInt()}%"
            val layout = textMeasurer.measure(
                text = labelText,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            val padX = 8f
            val padY = 4f
            val bgWidth = layout.size.width + padX * 2
            val bgHeight = layout.size.height + padY * 2
            val labelTop = (mapped.top - bgHeight).coerceAtLeast(0f)
            val labelLeft = mapped.left.coerceIn(0f, (size.width - bgWidth).coerceAtLeast(0f))

            drawRect(
                color = Color(0xCC171717),
                topLeft = Offset(labelLeft, labelTop),
                size = Size(bgWidth, bgHeight)
            )
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(labelLeft + padX, labelTop + padY)
            )
        }
    }
}
