package org.osm.voicenotes.feature.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.ui.GpsConfidenceBadge

/**
 * Eyes-Free / Low-Cognitive-Load Field Capture Overlay (`>= 64.dp` touch targets,
 * high-contrast dark surface, live waveform indicator, GPS lock badge, and polite TalkBack live region).
 */
@Composable
fun VoiceCaptureOverlayScreen(
    state: VoiceCaptureUiState,
    onStopAndSaveClick: () -> Unit,
    onReviewStagedNoteClick: (String) -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPermissionSettingsClick: () -> Unit = {}
) {
    Surface(
        color = Color(0xFF0D110E),
        contentColor = Color(0xFFF2F5F2),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "OpenStreetMap Voice Capture Overlay. ${state.statusHeadline}"
            }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp)
        ) {
            Text(
                text = state.statusHeadline,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                }
            )

            if (state.isCapturing) {
                val elapsedText = formatElapsedTime(state.elapsedMillis)
                Text(
                    text = elapsedText,
                    style = MaterialTheme.typography.displayMedium,
                    color = Color.White,
                    modifier = Modifier.semantics {
                        contentDescription = "Recording time $elapsedText"
                    }
                )
            }

            // Immediate GPS Lock Indicator
            state.lockedLocation?.let { location ->
                GpsConfidenceBadge(location = location)
            } ?: Text(
                text = "Acquiring high-accuracy GPS fix…",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFFFD54F),
                modifier = Modifier.semantics {
                    contentDescription = "Acquiring high-accuracy GPS coordinates"
                }
            )

            // Voice Waveform Visualizer for eyes-free glanceability
            if (state.isCapturing) {
                VoiceWaveformIndicator(amplitude = state.audioAmplitude)
            }

            // Live Transcription Readout
            Surface(
                color = Color(0xFF1A221D),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 88.dp)
            ) {
                val transcriptText = when {
                    state.liveTranscription.isNotBlank() -> state.liveTranscription
                    state.stagedNote != null -> "Your words are added to the note in a moment."
                    state.isCapturing -> "Listening… e.g. \"Missing crosswalk on Oak Street hashtag wheelchair\""
                    state.errorMessage != null -> state.errorMessage
                    state.deniedPermissions != null ->
                        "A voice note cannot be recorded without the microphone. " +
                            "Allow it in the app permissions, then record again."
                    else -> "Speak your observation clearly."
                }
                Text(
                    text = transcriptText,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (state.errorMessage != null) Color(0xFFFFB4AB) else Color.White,
                    modifier = Modifier
                        .padding(16.dp)
                        .semantics {
                            contentDescription = "Transcription: $transcriptText"
                        }
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Huge >= 64.dp touch targets for eyes-free outdoor / cycling / driving safety
            if (state.deniedPermissions != null) {
                Button(
                    onClick = onOpenPermissionSettingsClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 64.dp)
                        .semantics { contentDescription = "Open app permissions" }
                ) {
                    Text(
                        text = "Open app permissions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else if (state.isCapturing) {
                Button(
                    onClick = onStopAndSaveClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF1E8E3E),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 68.dp)
                        .semantics {
                            contentDescription = "Finish speaking and stage OpenStreetMap voice note"
                        }
                ) {
                    Text(
                        text = "Done Speaking — Stage Voice Note",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else if (state.stagedNote != null) {
                Button(
                    onClick = { onReviewStagedNoteClick(state.stagedNote.id) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF1E8E3E),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 64.dp)
                        .semantics {
                            contentDescription = "Review staged voice note on OpenStreetMap"
                        }
                ) {
                    Text(
                        text = "Review Note on Map",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            OutlinedButton(
                onClick = onDismissClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
                    .semantics {
                        contentDescription = if (state.isCapturing) {
                            "Cancel and discard this recording"
                        } else {
                            "Close voice capture overlay"
                        }
                    }
            ) {
                Text(
                    text = when {
                        state.stagedNote != null -> "Done (Review Later)"
                        state.isCapturing -> "Cancel and discard"
                        else -> "Close"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
            }
        }
    }
}

/** Formats a recording length as `m:ss`. */
internal fun formatElapsedTime(elapsedMillis: Long): String {
    val totalSeconds = elapsedMillis / 1_000L
    val seconds = (totalSeconds % 60L).toString().padStart(2, '0')
    return "${totalSeconds / 60L}:$seconds"
}

@Composable
private fun VoiceWaveformIndicator(
    amplitude: Float,
    modifier: Modifier = Modifier
) {
    val barMultipliers = listOf(0.4f, 0.75f, 1.0f, 0.85f, 0.5f, 0.9f, 0.6f)
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .semantics {
                contentDescription = "Microphone active waveform indicator"
            }
    ) {
        barMultipliers.forEachIndexed { index, factor ->
            val heightDp = (12f + (amplitude.coerceIn(0.05f, 1.0f) * factor * 36f)).dp
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .height(heightDp)
                    .background(Color(0xFF66E28F), shape = RoundedCornerShape(4.dp))
            )
            if (index < barMultipliers.lastIndex) {
                Spacer(modifier = Modifier.width(6.dp))
            }
        }
    }
}
