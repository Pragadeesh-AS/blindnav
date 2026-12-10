package com.blindnavai.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.blindnavai.app.accessibility.accessibleButtonSemantics
import com.blindnavai.app.audio.SpeechPriority
import com.blindnavai.app.ui.components.BlindNavTopBar
import com.blindnavai.app.utilities.SafetyConstants

@Composable
fun HelpScreen(
    onSpeakGuide: (String, SpeechPriority) -> Unit,
    onBack: () -> Unit
) {
    val fullGuideSpeech = buildString {
        append("BlindNav AI Usage Instructions. ")
        append(SafetyConstants.FULL_DISCLAIMER)
        append(" Navigation Assistant uses your selected camera to announce detected objects in left, center, or right regions. Monocular detection cannot reliably measure exact distance or confirm a path is clear. ")
        append("Reading Assistant captures printed signs or documents and reads recognized text aloud offline. ")
        append("GPS Navigation provides compass heading and distance to waypoints you save locally. ")
        append("Say Navigate, Read text, Scan, GPS, Where am I, Emergency, History, Settings, or Stop.")
    }

    Scaffold(
        topBar = { BlindNavTopBar(title = "Help & Usage Instructions", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Button(
                onClick = { onSpeakGuide(fullGuideSpeech, SpeechPriority.READING) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .accessibleButtonSemantics("Read entire help guide aloud")
            ) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Read Guide Aloud", style = MaterialTheme.typography.labelLarge)
            }

            HelpSection(
                title = "1. Safety & Assistive Boundaries",
                body = SafetyConstants.FULL_DISCLAIMER
            )

            HelpSection(
                title = "2. Live Navigation Assistant",
                body = "Hold your phone steady at chest height pointing forward. BlindNav AI runs EfficientDet-Lite0 offline to identify common objects (such as people, chairs, vehicles, or benches) and announces their region (left, ahead, right). Monocular detection uses visual prominence only and cannot reliably measure distance or guarantee an unobstructed path."
            )

            HelpSection(
                title = "3. Reading Assistant",
                body = "Point the camera at printed text, signs, or labels and tap 'Scan Text Now' (or say 'Scan'). Recognized text is spoken immediately and saved locally to Reading History."
            )

            HelpSection(
                title = "4. Push-to-Talk Voice Commands",
                body = "Tap 'Speak Command' and say: 'Start navigation', 'Stop navigation', 'Open reading assistant', 'Read this', 'Scan text', 'Pause reading', 'Resume reading', 'Repeat', 'Stop speaking', 'Go home', 'Open settings', 'Navigate to <place>', 'Emergency assistance', or 'Help'."
            )

            HelpSection(
                title = "5. GPS Navigation & Emergency Assistance",
                body = "GPS Navigation lets you type or speak a destination, save frequently visited places locally, get offline compass bearing to GPS-pinned places, and launch external walking directions via Google Maps or your web browser (when online). Camera obstacle detection pauses when you leave BlindNav AI for an external map app. Emergency Assistance helps you speak or share your coordinates and open the phone dialer after explicit confirmation."
            )
        }
    }
}

@Composable
private fun HelpSection(title: String, body: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
