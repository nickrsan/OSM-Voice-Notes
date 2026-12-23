package org.osm.voicenotes.feature.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.platform.CapturePermissionStatus
import org.osm.voicenotes.core.ui.OsmEnvironmentChip
import org.osm.voicenotes.core.ui.OsmIcons
import org.osm.voicenotes.core.ui.OsmScreen
import org.osm.voicenotes.core.ui.OsmStatusChip

/**
 * The Record tab, the app's home screen: one large button to start a note, and while recording,
 * the timer, level meter and stop button. Explains itself when the microphone is denied.
 *
 * @param silenceTimeoutSeconds Null when stopping on silence is switched off.
 */
@Composable
fun RecordScreen(
    state: VoiceCaptureUiState,
    environment: OsmEnvironment,
    permissionStatus: CapturePermissionStatus,
    silenceTimeoutSeconds: Int?,
    onRecordClick: () -> Unit,
    onStopClick: () -> Unit,
    onCancelClick: () -> Unit,
    onReviewNoteClick: (String) -> Unit,
    onOpenPermissionSettingsClick: () -> Unit,
    onDrivingModeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isRecording = state.isCapturing && !state.isStagingSuppliedText
    // The card goes away by itself once the user has granted the microphone in the settings.
    val isMicrophoneDenied = state.deniedPermissions != null && !permissionStatus.microphoneGranted

    OsmScreen(
        title = if (isRecording) "Recording" else "Record",
        modifier = modifier,
        actions = { OsmEnvironmentChip(environment) }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            // Spread over the whole height, but still scrollable in landscape or with large text.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth()
                    .heightIn(min = maxHeight)
                    .padding(16.dp)
            ) {
                when {
                    isMicrophoneDenied -> MicrophoneDeniedContent(
                        permissionStatus = permissionStatus,
                        onRecordClick = onRecordClick,
                        onOpenPermissionSettingsClick = onOpenPermissionSettingsClick
                    )

                    isRecording -> RecordingContent(
                        state = state,
                        silenceTimeoutSeconds = silenceTimeoutSeconds,
                        onStopClick = onStopClick,
                        onCancelClick = onCancelClick
                    )

                    else -> IdleContent(
                        state = state,
                        silenceTimeoutSeconds = silenceTimeoutSeconds,
                        onRecordClick = onRecordClick,
                        onReviewNoteClick = onReviewNoteClick,
                        onDrivingModeClick = onDrivingModeClick
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordingContent(
    state: VoiceCaptureUiState,
    silenceTimeoutSeconds: Int?,
    onStopClick: () -> Unit,
    onCancelClick: () -> Unit
) {
    CaptureGpsChip(
        location = state.lockedLocation,
        suffix = "locked".takeIf { state.lockedLocation != null }
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RecordingTime(state.elapsedMillis)
        AudioLevelBars(state.audioAmplitude)
        StopRecordingButton(size = 148.dp, onClick = onStopClick)
        if (state.liveTranscription.isNotBlank()) {
            Text(text = state.liveTranscription, textAlign = TextAlign.Center)
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HeadlineText("Tap to stop and save")
        HintText(automaticStopHint(silenceTimeoutSeconds))
        TextButton(
            onClick = onCancelClick,
            modifier = Modifier
                .defaultMinSize(minHeight = 64.dp)
                .semantics { contentDescription = "Cancel and discard this recording" }
        ) {
            Text("Cancel and discard")
        }
    }
}

@Composable
private fun IdleContent(
    state: VoiceCaptureUiState,
    silenceTimeoutSeconds: Int?,
    onRecordClick: () -> Unit,
    onReviewNoteClick: (String) -> Unit,
    onDrivingModeClick: () -> Unit
) {
    val isBusy = state.isSaving || state.isAwaitingPermission || state.isStagingSuppliedText
    CaptureGpsChip(location = state.lockedLocation)

    CaptureRoundButton(
        icon = OsmIcons.Mic,
        description = "Capture a new OpenStreetMap Voice Note",
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        ringColor = MaterialTheme.colorScheme.primaryContainer,
        size = 148.dp,
        enabled = !isBusy,
        onClick = onRecordClick,
        modifier = Modifier.alpha(if (isBusy) 0.4f else 1f)
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        state.stagedNote?.let { note ->
            NoteSavedCard(
                text = state.liveTranscription,
                onReviewClick = { onReviewNoteClick(note.id) }
            )
        }
        state.errorMessage?.let { message ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = message, modifier = Modifier.padding(12.dp))
            }
        }

        HeadlineText(if (isBusy) state.statusHeadline else "Tap to record a note")
        HintText(
            if (silenceTimeoutSeconds == null) {
                "Stops when you tap again"
            } else {
                "Stops when you tap again or after $silenceTimeoutSeconds s of silence"
            }
        )
        FilledTonalButton(
            onClick = onDrivingModeClick,
            modifier = Modifier
                .defaultMinSize(minHeight = 64.dp)
                .semantics { contentDescription = "Open driving mode" }
        ) {
            Icon(OsmIcons.Car, contentDescription = null)
            Text(text = "Driving mode", modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun MicrophoneDeniedContent(
    permissionStatus: CapturePermissionStatus,
    onRecordClick: () -> Unit,
    onOpenPermissionSettingsClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                HeadlineText("Microphone access is off", textAlign = TextAlign.Start)
                Text(
                    text = "Voice notes can't be recorded without the microphone. " +
                        "Location is also needed to place each note on the map.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(
                    onClick = onOpenPermissionSettingsClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.onErrorContainer,
                        contentColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 64.dp)
                        .semantics { contentDescription = "Open app permissions" }
                ) {
                    Text("Open app permissions")
                }
            }
        }
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                PermissionRow("Microphone", permissionStatus.microphoneGranted, deniedLabel = "Denied")
                PermissionRow("Location", permissionStatus.locationGranted, deniedLabel = "Denied")
                PermissionRow("Notifications", permissionStatus.notificationsGranted, deniedLabel = "Optional")
            }
        }
    }

    // Tapping it asks again, which works while Android still shows the dialog.
    CaptureRoundButton(
        icon = OsmIcons.Mic,
        description = "Try recording again",
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        ringColor = MaterialTheme.colorScheme.primaryContainer,
        size = 96.dp,
        onClick = onRecordClick,
        modifier = Modifier.alpha(0.4f).padding(16.dp)
    )
}

@Composable
private fun PermissionRow(name: String, isGranted: Boolean, deniedLabel: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
    ) {
        Text(text = name, modifier = Modifier.weight(1f))
        val colors = MaterialTheme.colorScheme
        OsmStatusChip(
            label = if (isGranted) "Allowed" else deniedLabel,
            containerColor = when {
                isGranted -> colors.primaryContainer
                deniedLabel == "Denied" -> colors.errorContainer
                else -> colors.surfaceContainerHigh
            },
            contentColor = when {
                isGranted -> colors.onPrimaryContainer
                deniedLabel == "Denied" -> colors.onErrorContainer
                else -> colors.onSurfaceVariant
            }
        )
    }
}

/** Confirms the last recording and offers to review it straight away. */
@Composable
private fun NoteSavedCard(text: String, onReviewClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 4.dp)
        ) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(text = "Note saved", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = text.ifBlank { "Its text is added in a moment." },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2
                )
            }
            TextButton(
                onClick = onReviewClick,
                modifier = Modifier
                    .defaultMinSize(minHeight = 64.dp)
                    .semantics { contentDescription = "Review staged voice note on OpenStreetMap" }
            ) {
                Text("Review")
            }
        }
    }
}

/** The main instruction of the screen; TalkBack announces it when it changes. */
@Composable
private fun HeadlineText(text: String, textAlign: TextAlign = TextAlign.Center) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        textAlign = textAlign,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
}
