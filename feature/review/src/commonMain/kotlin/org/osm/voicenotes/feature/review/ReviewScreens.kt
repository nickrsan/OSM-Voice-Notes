package org.osm.voicenotes.feature.review

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.CardinalDirection
import org.osm.voicenotes.core.model.NearbyOsmElement
import org.osm.voicenotes.core.model.OsmPresetAndWikiCatalog
import org.osm.voicenotes.core.model.OsmTag
import org.osm.voicenotes.core.model.TagSuggestionBundle
import org.osm.voicenotes.core.model.TagUploadNoteDisposition
import org.osm.voicenotes.core.model.TagUploadTarget
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.platform.AudioPlaybackState
import org.osm.voicenotes.core.ui.GpsConfidenceBadge
import org.osm.voicenotes.core.ui.OsmEnvironmentBanner
import org.osm.voicenotes.feature.map.OsmMapView
import org.osm.voicenotes.feature.map.OsmMapViewportState

/**
 * Staged Notes Queue screen displaying pending field notes (`STAGED_NEEDS_REVIEW`),
 * offline upload queue (`QUEUED_FOR_UPLOAD`), and uploaded history (`UPLOADED`),
 * with merged TalkBack semantics and a prominent Quick Voice Capture button.
 */
@Composable
fun StagedNotesListScreen(
    state: StagedNotesListUiState,
    onSelectFilter: (NotesQueueFilter) -> Unit,
    onNoteClick: (String) -> Unit,
    onLaunchVoiceCaptureClick: () -> Unit,
    onOpenAccountClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        OsmEnvironmentBanner(environment = state.activeEnvironment)

        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "OSM Voice Notes",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenAccountClick,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .semantics { contentDescription = "Open OpenStreetMap Account and OAuth Login" }
                    ) {
                        Text("Account")
                    }
                    OutlinedButton(
                        onClick = onOpenSettingsClick,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .semantics { contentDescription = "Open application settings" }
                    ) {
                        Text("Settings")
                    }
                }
            }

            // Prominent Hands-Free Capture Trigger Button
            Button(
                onClick = onLaunchVoiceCaptureClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .semantics {
                        contentDescription = "Capture a new OpenStreetMap Voice Note"
                    }
            ) {
                Text(
                    text = "Mic: Capture New OSM Voice Note",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            // Queue Status Filter Tabs
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = state.activeFilter == NotesQueueFilter.NEEDS_REVIEW,
                    onClick = { onSelectFilter(NotesQueueFilter.NEEDS_REVIEW) },
                    label = { Text("Needs Review (${state.stagedNeedsReviewCount})") },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
                FilterChip(
                    selected = state.activeFilter == NotesQueueFilter.QUEUED_OR_FAILED,
                    onClick = { onSelectFilter(NotesQueueFilter.QUEUED_OR_FAILED) },
                    label = { Text("Queue (${state.queuedForUploadCount})") },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
                FilterChip(
                    selected = state.activeFilter == NotesQueueFilter.UPLOADED_HISTORY,
                    onClick = { onSelectFilter(NotesQueueFilter.UPLOADED_HISTORY) },
                    label = { Text("Uploaded (${state.uploadedCount})") },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
            }

            if (state.filteredNotes.isEmpty()) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No notes in ${state.activeFilter.displayName}. Say \"OK Google, capture an OpenStreetMap Voice Note\" or tap the button above.",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.filteredNotes, key = { it.id }) { note ->
                        StagedNoteCard(
                            note = note,
                            onClick = { onNoteClick(note.id) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Accessible staged note card with merged semantic node announcement for TalkBack / VoiceOver.
 */
@Composable
fun StagedNoteCard(
    note: VoiceNote,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spokenSummary = buildStagedNoteAccessibilityAnnouncement(note)

    Card(
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = spokenSummary
            }
            .clickable(onClick = onClick)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                GpsConfidenceBadge(location = note.capturedLocation)
                Text(
                    text = when {
                        !note.hasPlayableAudio -> "Text Only"
                        note.hasUploadableText -> "Audio (.m4a) + Text"
                        else -> "Audio only"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = note.displayText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            if (note.extractedHashtags.isNotEmpty()) {
                Text(
                    text = "Tags: ${note.extractedHashtags.joinToString(" ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            note.uploadedOsmNoteId?.let { osmId ->
                Text(
                    text = "Uploaded to OpenStreetMap Note #$osmId",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
            }

            note.lastErrorMessage?.let { errorMsg ->
                Text(
                    text = errorMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/**
 * Interactive Desk Review screen combining:
 * - Interactive MapLibre `OsmMapView` with draggable pin + GPS accuracy circle + nearby OSM notes
 * - Accessible 5-meter cardinal pin-nudge buttons (`North`, `South`, `East`, `West`) & "Reset to Original GPS"
 * - `AudioPlayerBar` for listening back to staged `.m4a` field recordings
 * - Editable note text field with hashtag extraction
 * - Nearby Open OSM Notes duplicate warning banner with "Comment on Note #ID" toggle
 * - "Approve & Upload" and "Discard Note" CTAs
 */
@Composable
fun NoteReviewDetailScreen(
    state: NoteReviewDetailUiState,
    onPinDragged: (Double, Double) -> Unit,
    onNudgePin: (CardinalDirection) -> Unit,
    onResetPinToOriginalGps: () -> Unit,
    onEditedTextChanged: (String) -> Unit,
    onSelectTargetExistingNote: (Long?) -> Unit,
    onToggleAudioPlayback: () -> Unit,
    onSeekAudio: (Long) -> Unit,
    onApproveAndUploadClick: () -> Unit,
    onDiscardNoteClick: () -> Unit,
    onBackClick: () -> Unit,
    onRegenerateTagSuggestions: () -> Unit = {},
    onSelectPresetBundle: (TagSuggestionBundle) -> Unit = {},
    onToggleSuggestedTag: (OsmTag) -> Unit = {},
    onAddOrUpdateCustomTag: (String, String) -> Unit = { _, _ -> },
    onRemoveSelectedTag: (String) -> Unit = {},
    onSelectTagUploadTargetNewNode: () -> Unit = {},
    onSelectTagUploadTargetExistingElement: (NearbyOsmElement) -> Unit = {},
    onSelectTagUploadDisposition: (TagUploadNoteDisposition) -> Unit = {},
    onUploadSelectedTagsClick: () -> Unit = {},
    onOpenWikiUrl: (String) -> Unit = {},
    onTranscribeAgainClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val note = state.note
    if (note == null) {
        Column(modifier = modifier.padding(24.dp)) {
            Text("Loading voice note…")
            OutlinedButton(onClick = onBackClick) { Text("Back") }
        }
        return
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onBackClick,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { contentDescription = "Back to staged notes list" }
            ) {
                Text("Back")
            }
            GpsConfidenceBadge(location = note.capturedLocation)
        }

        // Interactive MapLibre Map Preview
        OsmMapView(
            viewportState = OsmMapViewportState(
                capturedLocation = note.capturedLocation,
                refinedLatitude = state.refinedLatitude,
                refinedLongitude = state.refinedLongitude,
                nearbyOpenNotes = state.nearbyOpenNotes,
                selectedNearbyOsmNoteId = state.targetExistingOsmNoteId
            ),
            onPinDragged = onPinDragged,
            onNearbyNoteClicked = { nearby ->
                onSelectTargetExistingNote(nearby.osmNoteId)
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(250.dp)
        )

        // Accessible 5-Meter Cardinal Pin-Nudge Controls & Reset to Original GPS
        Card(
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = "Pin Adjustment (Offset from original GPS: ${state.pinOffsetMeters.toInt()}m)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CardinalDirection.entries.forEach { direction ->
                        OutlinedButton(
                            onClick = { onNudgePin(direction) },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .semantics {
                                    contentDescription = "Move Pin ${direction.name.lowercase()} by 5 meters"
                                }
                        ) {
                            Text("${direction.name.first()} 5m")
                        }
                    }
                }
                if (state.pinOffsetMeters >= 0.5) {
                    OutlinedButton(
                        onClick = onResetPinToOriginalGps,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .semantics {
                                contentDescription = "Reset pin to original captured GPS coordinates"
                            }
                    ) {
                        Text("Reset Pin to Original GPS Coordinates")
                    }
                }
            }
        }

        // Raw Audio Recording Playback Bar (.m4a)
        if (note.hasPlayableAudio) {
            AudioPlayerBar(
                playbackState = state.audioPlaybackState,
                totalDurationMillis = note.audioDurationMillis ?: 0L,
                onTogglePlayPause = onToggleAudioPlayback,
                onSeekTo = onSeekAudio
            )
        }

        // Nearby Open OSM Notes Duplicate Prevention Warning Banner
        if (state.hasNearbyDuplicateWarning) {
            NearbyOsmNotesWarningBanner(
                nearbyNotes = state.nearbyOpenNotes,
                selectedExistingNoteId = state.targetExistingOsmNoteId,
                onSelectExistingNote = onSelectTargetExistingNote
            )
        }

        // Why there is no text yet, and what can be done about it
        if (!state.hasUploadableText) {
            TranscriptionStatusNotice(
                note = note,
                canTranscribeAgain = state.canTranscribeAgain,
                onTranscribeAgainClick = onTranscribeAgainClick
            )
        }

        // Editable Transcription Text Field
        OutlinedTextField(
            value = state.editedText,
            onValueChange = onEditedTextChanged,
            label = { Text("OpenStreetMap Note Text (Spoken hashtags convert to #tags)") },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 110.dp)
                .semantics {
                    contentDescription = "Editable OpenStreetMap note transcription text"
                }
        )

        if (state.extractedHashtags.isNotEmpty()) {
            Text(
                text = "Extracted OSM Hashtags: ${state.extractedHashtags.joinToString(" ")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Optional On-Device AI Tagging Suggestions & OSM Changeset Upload Panel
        if (state.aiTagSuggestionsEnabled) {
            OnDeviceAiTagSuggestionsCard(
                state = state,
                onRegenerateTagSuggestions = onRegenerateTagSuggestions,
                onSelectPresetBundle = onSelectPresetBundle,
                onToggleSuggestedTag = onToggleSuggestedTag,
                onAddOrUpdateCustomTag = onAddOrUpdateCustomTag,
                onRemoveSelectedTag = onRemoveSelectedTag,
                onSelectTagUploadTargetNewNode = onSelectTagUploadTargetNewNode,
                onSelectTagUploadTargetExistingElement = onSelectTagUploadTargetExistingElement,
                onSelectTagUploadDisposition = onSelectTagUploadDisposition,
                onUploadSelectedTagsClick = onUploadSelectedTagsClick,
                onOpenWikiUrl = onOpenWikiUrl
            )
        }

        state.statusMessage?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Primary Approve & Upload CTA
        val approveButtonLabel = if (state.targetExistingOsmNoteId != null) {
            "Approve & Add Comment to OSM Note #${state.targetExistingOsmNoteId}"
        } else {
            "Approve & Upload New OSM Note"
        }

        Button(
            onClick = onApproveAndUploadClick,
            enabled = !state.isSubmitting && !note.requiresManualPinPlacement && state.hasUploadableText,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .semantics {
                    contentDescription = approveButtonLabel
                }
        ) {
            Text(
                text = approveButtonLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        OutlinedButton(
            onClick = onDiscardNoteClick,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .semantics {
                    contentDescription = "Discard staged voice note and delete audio file"
                }
        ) {
            Text("Discard Note & Delete Audio")
        }
    }
}

/** Explains a missing transcript and offers to transcribe the recording again. */
@Composable
private fun TranscriptionStatusNotice(
    note: VoiceNote,
    canTranscribeAgain: Boolean,
    onTranscribeAgainClick: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            // The text field may be empty because the user cleared it; say what the note says.
            text = note.copy(editedText = "").displayText,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        if (note.transcriptionStatus == TranscriptionStatus.FAILED) {
            note.lastErrorMessage?.let { reason ->
                Text(text = reason, style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(
            text = "A note needs text before it can be uploaded. You can type it yourself.",
            style = MaterialTheme.typography.bodySmall
        )
        if (canTranscribeAgain) {
            OutlinedButton(
                onClick = onTranscribeAgainClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { contentDescription = "Transcribe the recording again" }
            ) {
                Text("Transcribe again")
            }
        }
    }
}

@Composable
fun AudioPlayerBar(
    playbackState: AudioPlaybackState,
    totalDurationMillis: Long,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val effectiveDuration = playbackState.durationMillis.takeIf { it > 0L } ?: totalDurationMillis
    Card(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics {
                            contentDescription = if (playbackState.isPlaying) {
                                "Pause staged voice note audio"
                            } else {
                                "Play staged voice note audio"
                            }
                        }
                ) {
                    Text(if (playbackState.isPlaying) "Pause Audio" else "Play Original Audio (.m4a)")
                }
                Text(
                    text = "${playbackState.currentPositionMillis / 1000}s / ${effectiveDuration / 1000}s",
                    style = MaterialTheme.typography.labelMedium
                )
            }

            if (effectiveDuration > 0L) {
                Slider(
                    value = playbackState.currentPositionMillis.toFloat(),
                    onValueChange = { onSeekTo(it.toLong()) },
                    valueRange = 0f..effectiveDuration.toFloat(),
                    modifier = Modifier.semantics {
                        contentDescription = "Scrub staged audio recording position"
                    }
                )
            }
        }
    }
}

@Composable
private fun NearbyOsmNotesWarningBanner(
    nearbyNotes: List<org.osm.voicenotes.core.model.NearbyOsmNote>,
    selectedExistingNoteId: Long?,
    onSelectExistingNote: (Long?) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4E5)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Text(
                text = "Nearby Open OSM Notes (${nearbyNotes.size} within 150m) — Avoid Duplicates",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF663C00)
            )
            nearbyNotes.take(3).forEach { nearby ->
                val isSelected = selectedExistingNoteId == nearby.osmNoteId
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Note #${nearby.osmNoteId} (${nearby.distanceMeters.toInt()}m away)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF332000)
                        )
                        Text(
                            text = nearby.initialCommentText,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF332000)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onSelectExistingNote(if (isSelected) null else nearby.osmNoteId)
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .semantics {
                                contentDescription = if (isSelected) {
                                    "Switch back to creating a new OpenStreetMap note"
                                } else {
                                    "Add as comment to existing OpenStreetMap Note ${nearby.osmNoteId}"
                                }
                            }
                    ) {
                        Text(if (isSelected) "Create New Instead" else "Comment on #${nearby.osmNoteId}")
                    }
                }
            }
        }
    }
}

@Composable
private fun OnDeviceAiTagSuggestionsCard(
    state: NoteReviewDetailUiState,
    onRegenerateTagSuggestions: () -> Unit,
    onSelectPresetBundle: (TagSuggestionBundle) -> Unit,
    onToggleSuggestedTag: (OsmTag) -> Unit,
    onAddOrUpdateCustomTag: (String, String) -> Unit,
    onRemoveSelectedTag: (String) -> Unit,
    onSelectTagUploadTargetNewNode: () -> Unit,
    onSelectTagUploadTargetExistingElement: (NearbyOsmElement) -> Unit,
    onSelectTagUploadDisposition: (TagUploadNoteDisposition) -> Unit,
    onUploadSelectedTagsClick: () -> Unit,
    onOpenWikiUrl: (String) -> Unit
) {
    var customKey by remember { mutableStateOf("") }
    var customValue by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "On-Device AI Tagging Suggestions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Grounded in OpenStreetMap presets & wiki.openstreetmap.org guidance.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                OutlinedButton(
                    onClick = onRegenerateTagSuggestions,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics { contentDescription = "Regenerate on-device AI tag suggestions" }
                ) {
                    Text("Refresh")
                }
            }

            // 1. Suggested Presets & wiki.openstreetmap.org Guidance
            if (state.tagSuggestionBundles.isEmpty()) {
                Text(
                    text = "No automatic preset matched yet. You can add custom key=value tags below or edit the note text and tap Refresh.",
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                state.tagSuggestionBundles.forEach { bundle ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${bundle.presetDisplayName} (${bundle.modelBackendUsed})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { onOpenWikiUrl(bundle.wikiUrl) },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .semantics {
                                            contentDescription = "Open wiki.openstreetmap.org documentation for ${bundle.presetDisplayName}"
                                        }
                                ) {
                                    Text("OSM Wiki")
                                }
                            }
                            Text(
                                text = bundle.wikiGuidance,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                bundle.suggestedTags.forEach { tag ->
                                    val isSelected = state.selectedTags[tag.key] == tag.value
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { onToggleSuggestedTag(tag) },
                                        label = { Text(tag.tagString) },
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .semantics {
                                                contentDescription = "Toggle suggested OSM tag ${tag.tagString}. ${tag.wikiGuidanceSummary}"
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Active Selected Tags Summary & Custom Tag Input
            Text(
                text = "Selected Tags to Upload (${state.selectedTags.size}): " +
                    if (state.selectedTags.isEmpty()) "None"
                    else state.selectedTags.entries.joinToString(", ") { "${it.key}=${it.value}" },
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = customKey,
                    onValueChange = { customKey = it },
                    label = { Text("Key (e.g. surface)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = customValue,
                    onValueChange = { customValue = it },
                    label = { Text("Value (e.g. asphalt)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = {
                        if (customKey.isNotBlank() && customValue.isNotBlank()) {
                            onAddOrUpdateCustomTag(customKey, customValue)
                            customKey = ""
                            customValue = ""
                        }
                    },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics { contentDescription = "Add custom OpenStreetMap key=value tag" }
                ) {
                    Text("Add")
                }
            }

            if (customKey.isNotBlank()) {
                val wikiPreviewUrl = OsmPresetAndWikiCatalog.buildWikiTagUrl(customKey, customValue)
                OutlinedButton(
                    onClick = { onOpenWikiUrl(wikiPreviewUrl) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics { contentDescription = "Check wiki.openstreetmap.org guidance for $customKey" }
                ) {
                    Text("View wiki.openstreetmap.org guidance for $customKey")
                }
            }

            // 3. Target Selection: New Point (Node) at Pin vs. Existing Nearby Object (Node / Way / Relation)
            Text(
                text = "Target Location or Existing Map Object",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            val isNewPointTarget = state.selectedTagUploadTarget is TagUploadTarget.CreateNewNode ||
                state.selectedTagUploadTarget == null
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                RadioButton(
                    selected = isNewPointTarget,
                    onClick = onSelectTagUploadTargetNewNode,
                    modifier = Modifier.semantics {
                        contentDescription = "Create a new OpenStreetMap point Node at the refined pin coordinates"
                    }
                )
                Text(
                    text = "Create New Point (Node) at Map Pin (${state.refinedLatitude}, ${state.refinedLongitude})",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }

            state.nearbyOsmElements.forEach { element ->
                val isSelectedElement = (state.selectedTagUploadTarget as? TagUploadTarget.AttachToExistingElement)
                    ?.element?.let { it.elementId == element.elementId && it.elementType == element.elementType } == true
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    RadioButton(
                        selected = isSelectedElement,
                        onClick = { onSelectTagUploadTargetExistingElement(element) },
                        modifier = Modifier.semantics {
                            contentDescription = "Attach tags to existing ${element.elementType.displayLabel} ${element.displayTitle}"
                        }
                    )
                    Column(modifier = Modifier.padding(start = 6.dp)) {
                        Text(
                            text = "Attach to ${element.elementType.displayLabel}: ${element.displayTitle} (${element.distanceMeters.toInt()}m)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        if (element.primaryTagSummary.isNotBlank()) {
                            Text(
                                text = "Existing tags: ${element.primaryTagSummary}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            // 4. Per-Note Disposition Choice After Tag Upload
            Text(
                text = "After Uploading Tags — Note Disposition (Per Note)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            TagUploadNoteDisposition.entries.forEach { disposition ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    RadioButton(
                        selected = state.selectedTagUploadDisposition == disposition,
                        onClick = { onSelectTagUploadDisposition(disposition) },
                        modifier = Modifier.semantics {
                            contentDescription = "Set per-note tag upload disposition to ${disposition.displayTitle}"
                        }
                    )
                    Column(modifier = Modifier.padding(start = 6.dp)) {
                        Text(
                            text = disposition.displayTitle,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = disposition.description,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            Button(
                onClick = onUploadSelectedTagsClick,
                enabled = !state.isSubmitting && state.selectedTags.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .semantics {
                        contentDescription = "Upload selected OpenStreetMap tags via Changeset"
                    }
            ) {
                Text(
                    text = "Upload Selected Tags (${state.selectedTags.size}) to OpenStreetMap",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
