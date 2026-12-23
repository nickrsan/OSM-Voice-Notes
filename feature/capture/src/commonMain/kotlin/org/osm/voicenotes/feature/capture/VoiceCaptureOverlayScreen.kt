package org.osm.voicenotes.feature.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.ui.OsmEnvironmentChip

/**
 * The quick capture sheet shown over other apps (Record Note icon, tile, widget, shortcut):
 * a bottom sheet with `>= 64.dp` touch targets, level meter, GPS chip and a polite TalkBack
 * live region. The window behind it is dimmed.
 *
 * @param silenceTimeoutSeconds Null when stopping on silence is switched off.
 */
@Composable
fun VoiceCaptureOverlayScreen(
    state: VoiceCaptureUiState,
    onStopAndSaveClick: () -> Unit,
    onReviewStagedNoteClick: (String) -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPermissionSettingsClick: () -> Unit = {},
    environment: OsmEnvironment = OsmEnvironment.SANDBOX,
    silenceTimeoutSeconds: Int? = null
) {
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f))
            .statusBarsPadding()
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = "OpenStreetMap Voice Capture Overlay. ${state.statusHeadline}"
                }
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                // Drag handle of a Material bottom sheet (decoration only).
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(4.dp)
                        .background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp))
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    CaptureGpsChip(location = state.lockedLocation)
                    Spacer(modifier = Modifier.weight(1f))
                    OsmEnvironmentChip(environment)
                }

                if (state.isCapturing && !state.isStagingSuppliedText) {
                    RecordingSheetContent(state, silenceTimeoutSeconds, onStopAndSaveClick, onDismissClick)
                } else {
                    SheetStatusContent(
                        state = state,
                        onReviewStagedNoteClick = onReviewStagedNoteClick,
                        onOpenPermissionSettingsClick = onOpenPermissionSettingsClick,
                        onDismissClick = onDismissClick
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordingSheetContent(
    state: VoiceCaptureUiState,
    silenceTimeoutSeconds: Int?,
    onStopAndSaveClick: () -> Unit,
    onDismissClick: () -> Unit
) {
    RecordingTime(state.elapsedMillis)
    AudioLevelBars(state.audioAmplitude)
    StopRecordingButton(size = 120.dp, onClick = onStopAndSaveClick)
    if (state.liveTranscription.isNotBlank()) {
        Text(text = state.liveTranscription, textAlign = TextAlign.Center)
    }
    Text(text = "Tap to stop and save", style = MaterialTheme.typography.titleMedium)
    if (silenceTimeoutSeconds != null) {
        Text(
            text = automaticStopHint(silenceTimeoutSeconds),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    SheetTextButton("Cancel and discard", "Cancel and discard this recording", onDismissClick)
}

/** Everything that is not a running recording: starting, saving, saved, or why it cannot record. */
@Composable
private fun SheetStatusContent(
    state: VoiceCaptureUiState,
    onReviewStagedNoteClick: (String) -> Unit,
    onOpenPermissionSettingsClick: () -> Unit,
    onDismissClick: () -> Unit
) {
    Text(
        text = state.statusHeadline,
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
    val detail = when {
        state.liveTranscription.isNotBlank() -> state.liveTranscription
        state.stagedNote != null -> "Your words are added to the note in a moment."
        state.errorMessage != null -> state.errorMessage
        state.deniedPermissions != null ->
            "A voice note cannot be recorded without the microphone. " +
                "Allow it in the app permissions, then record again."
        else -> null
    }
    if (detail != null) {
        Text(
            text = detail,
            textAlign = TextAlign.Center,
            color = if (state.errorMessage != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
    }

    val stagedNote = state.stagedNote
    if (state.deniedPermissions != null) {
        SheetButton("Open app permissions", "Open app permissions", onOpenPermissionSettingsClick)
    } else if (stagedNote != null) {
        SheetButton("Review note on map", "Review staged voice note on OpenStreetMap") {
            onReviewStagedNoteClick(stagedNote.id)
        }
    }
    SheetTextButton(
        label = if (stagedNote != null) "Done (review later)" else "Close",
        description = "Close voice capture overlay",
        onClick = onDismissClick
    )
}

@Composable
private fun SheetButton(label: String, description: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .semantics { contentDescription = description }
    ) {
        Text(text = label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SheetTextButton(label: String, description: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .semantics { contentDescription = description }
    ) {
        Text(text = label, style = MaterialTheme.typography.titleMedium)
    }
}
