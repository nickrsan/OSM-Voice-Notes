package org.osm.voicenotes.feature.review

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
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
import org.osm.voicenotes.core.ui.LocalOsmExtraColors
import org.osm.voicenotes.core.ui.OsmEnvironmentChip
import org.osm.voicenotes.core.ui.OsmIcons
import org.osm.voicenotes.core.ui.OsmScreen
import org.osm.voicenotes.core.ui.formatElapsedTime
import org.osm.voicenotes.feature.map.OsmMapView
import org.osm.voicenotes.feature.map.OsmMapViewportState
import kotlin.math.round

/**
 * The Notes tab: Material tabs for notes awaiting review (`STAGED_NEEDS_REVIEW`), the offline
 * upload queue (`QUEUED_FOR_UPLOAD`) and uploaded history (`UPLOADED`), with a card per note.
 */
@Composable
fun StagedNotesListScreen(
    state: StagedNotesListUiState,
    onSelectFilter: (NotesQueueFilter) -> Unit,
    onNoteClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OsmScreen(
        title = "Notes",
        modifier = modifier,
        actions = { OsmEnvironmentChip(state.activeEnvironment) }
    ) {
        TabRow(selectedTabIndex = state.activeFilter.ordinal) {
            NotesQueueFilter.entries.forEach { filter ->
                val count = when (filter) {
                    NotesQueueFilter.NEEDS_REVIEW -> state.stagedNeedsReviewCount
                    NotesQueueFilter.QUEUED_OR_FAILED -> state.queuedForUploadCount
                    NotesQueueFilter.UPLOADED_HISTORY -> state.uploadedCount
                }
                Tab(
                    selected = state.activeFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    text = { Text("${filter.displayName} $count", maxLines = 1) },
                    modifier = Modifier.semantics {
                        contentDescription = "${filter.displayName}, $count notes"
                    }
                )
            }
        }

        if (state.filteredNotes.isEmpty()) {
            Text(
                text = "No notes in ${state.activeFilter.displayName}. " +
                    "Say \"Hey Google, open Record Note\" or use the Record tab.",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(24.dp)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(16.dp),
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
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                GpsConfidenceBadge(location = note.capturedLocation, showGpsPrefix = false)
                Text(
                    text = listOfNotNull(
                        formatNoteTime(note.createdAt, Clock.System.now(), TimeZone.currentSystemDefault()),
                        note.audioDurationMillis?.let(::formatElapsedTime)
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (note.hasUploadableText) {
                Text(text = note.displayText, style = MaterialTheme.typography.titleMedium)
            } else {
                // No text yet: say why, with an icon that tells the states apart at a glance.
                val isPending = note.transcriptionStatus == TranscriptionStatus.PENDING
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isPending) OsmIcons.Mic else OsmIcons.Play,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = note.displayText,
                        fontStyle = if (isPending) FontStyle.Italic else FontStyle.Normal,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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

/** "Today 9:32" for notes from today, otherwise "3 Dec 9:32". */
internal fun formatNoteTime(createdAt: Instant, now: Instant, timeZone: TimeZone): String {
    val created = createdAt.toLocalDateTime(timeZone)
    val day = if (created.date == now.toLocalDateTime(timeZone).date) {
        "Today"
    } else {
        val month = created.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
        "${created.dayOfMonth} $month"
    }
    return "$day ${created.hour}:${created.minute.toString().padStart(2, '0')}"
}

/**
 * Interactive Desk Review screen: a top bar with the GPS accuracy, a fixed `OsmMapView` whose pin
 * stays centred, and below it a scrolling area with:
 * - Accessible 5-meter cardinal pin-nudge buttons (`North`, `South`, `East`, `West`) & "Reset to Original GPS"
 * - `AudioPlayerBar` for listening back to staged `.m4a` field recordings
 * - Editable note text field with hashtag extraction
 * - A collapsible section with the nearby open notes ("Comment on Note #ID") and tag suggestions
 *
 * "Discard" and "Upload" stay pinned at the bottom.
 *
 * @param mapContent The map. Replaced in UI tests, where the native map library cannot load.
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
    modifier: Modifier = Modifier,
    mapContent: @Composable (OsmMapViewportState, Modifier) -> Unit = { viewport, mapModifier ->
        OsmMapView(
            viewportState = viewport,
            onPinDragged = onPinDragged,
            onNearbyNoteClicked = { nearby -> onSelectTargetExistingNote(nearby.osmNoteId) },
            modifier = mapModifier
        )
    }
) {
    val note = state.note
    OsmScreen(
        title = "Review note",
        modifier = modifier,
        onBackClick = onBackClick,
        backContentDescription = "Back to staged notes list",
        actions = {
            if (note != null) {
                GpsConfidenceBadge(
                    location = note.capturedLocation,
                    showGpsPrefix = false,
                    modifier = Modifier.padding(end = 12.dp)
                )
            }
        },
        bottomBar = note?.let {
            {
                ReviewActionBar(
                    state = state,
                    note = it,
                    onApproveAndUploadClick = onApproveAndUploadClick,
                    onDiscardNoteClick = onDiscardNoteClick
                )
            }
        }
    ) {
        if (note == null) {
            Text(text = "Loading voice note…", modifier = Modifier.padding(24.dp))
            return@OsmScreen
        }

        mapContent(
            OsmMapViewportState(
                capturedLocation = note.capturedLocation,
                refinedLatitude = state.refinedLatitude,
                refinedLongitude = state.refinedLongitude,
                // Without a fix there is nowhere to start from, so show the world to zoom into.
                zoomLevel = if (note.requiresManualPinPlacement) WORLD_ZOOM else STREET_ZOOM,
                nearbyOpenNotes = state.nearbyOpenNotes,
                selectedNearbyOsmNoteId = state.targetExistingOsmNoteId
            ),
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(200.dp)
                .clip(MaterialTheme.shapes.medium)
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            PinControls(
                state = state,
                note = note,
                onNudgePin = onNudgePin,
                onResetPinToOriginalGps = onResetPinToOriginalGps
            )

            // Raw Audio Recording Playback Bar (.m4a)
            if (note.hasPlayableAudio) {
                AudioPlayerBar(
                    playbackState = state.audioPlaybackState,
                    totalDurationMillis = note.audioDurationMillis ?: 0L,
                    onTogglePlayPause = onToggleAudioPlayback,
                    onSeekTo = onSeekAudio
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
                label = { Text("Note text") },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 96.dp)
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

            if (state.hasNearbyDuplicateWarning || state.aiTagSuggestionsEnabled) {
                var isExpanded by rememberSaveable(note.id) { mutableStateOf(false) }
                SuggestionsHeader(
                    state = state,
                    isExpanded = isExpanded,
                    onToggle = { isExpanded = !isExpanded }
                )
                if (isExpanded) {
                    // Nearby Open OSM Notes Duplicate Prevention Warning Banner
                    if (state.hasNearbyDuplicateWarning) {
                        NearbyOsmNotesWarningBanner(
                            nearbyNotes = state.nearbyOpenNotes,
                            selectedExistingNoteId = state.targetExistingOsmNoteId,
                            onSelectExistingNote = onSelectTargetExistingNote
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
                }
            }
        }
    }
}

private const val STREET_ZOOM = 17.5
private const val WORLD_ZOOM = 2.0

/** Where the pin is, and the 3×3 pad that moves it without a drag gesture. */
@Composable
private fun PinControls(
    state: NoteReviewDetailUiState,
    note: VoiceNote,
    onNudgePin: (CardinalDirection) -> Unit,
    onResetPinToOriginalGps: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
            Text(
                text = if (note.requiresManualPinPlacement) {
                    "No GPS fix: move the map so the pin is where you were."
                } else {
                    "Move the map under the pin, or nudge it 5 m."
                },
                style = MaterialTheme.typography.bodySmall
            )
            if (!note.capturedLocation.isMissingFix) {
                Text(
                    text = "Moved ${state.pinOffsetMeters.toInt()} m from GPS fix.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                text = pinReadout(
                    latitude = state.refinedLatitude,
                    longitude = state.refinedLongitude,
                    bearingDegrees = note.capturedLocation.bearingDegrees,
                    speedMetersPerSecond = note.capturedLocation.speedMetersPerSecond
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Spacer(modifier = Modifier.size(PAD_SIZE))
                NudgeButton(CardinalDirection.NORTH, rotationDegrees = 0f, onNudgePin)
                Spacer(modifier = Modifier.size(PAD_SIZE))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                NudgeButton(CardinalDirection.WEST, rotationDegrees = -90f, onNudgePin)
                PadButton(
                    description = "Reset pin to original captured GPS coordinates",
                    enabled = state.pinOffsetMeters >= 0.5 && !note.capturedLocation.isMissingFix,
                    onClick = onResetPinToOriginalGps
                ) {
                    Text("Reset", style = MaterialTheme.typography.labelSmall)
                }
                NudgeButton(CardinalDirection.EAST, rotationDegrees = 90f, onNudgePin)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Spacer(modifier = Modifier.size(PAD_SIZE))
                NudgeButton(CardinalDirection.SOUTH, rotationDegrees = 180f, onNudgePin)
                Spacer(modifier = Modifier.size(PAD_SIZE))
            }
        }
    }
}

private val PAD_SIZE = 48.dp

@Composable
private fun NudgeButton(
    direction: CardinalDirection,
    rotationDegrees: Float,
    onNudgePin: (CardinalDirection) -> Unit
) {
    PadButton(
        description = "Move Pin ${direction.name.lowercase()} by 5 meters",
        onClick = { onNudgePin(direction) }
    ) {
        Icon(OsmIcons.ArrowUp, contentDescription = null, modifier = Modifier.rotate(rotationDegrees))
    }
}

@Composable
private fun PadButton(
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .size(PAD_SIZE)
            .semantics { contentDescription = description },
        content = content
    )
}

/** Position of the pin, followed by the heading and speed at capture when they are known. */
internal fun pinReadout(
    latitude: Double,
    longitude: Double,
    bearingDegrees: Float?,
    speedMetersPerSecond: Float?
): String {
    fun rounded(degrees: Double) = round(degrees * 100_000.0) / 100_000.0
    return listOfNotNull(
        "${rounded(latitude)}, ${rounded(longitude)}",
        bearingDegrees?.let { "heading ${it.toInt()}°" },
        speedMetersPerSecond?.let { "${round(it * 10f) / 10f} m/s" }
    ).joinToString(" · ")
}

/** Opens and closes the nearby notes and tag suggestions, and says what is inside. */
@Composable
private fun SuggestionsHeader(
    state: NoteReviewDetailUiState,
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    val title = if (state.aiTagSuggestionsEnabled) "Tag suggestions" else "Nearby open notes"
    val nearbyCount = state.nearbyOpenNotes.size
    val matchCount = state.tagSuggestionBundles.size
    val summary = listOfNotNull(
        when (nearbyCount) {
            0 -> null
            1 -> "1 nearby open note"
            else -> "$nearbyCount nearby open notes"
        },
        when {
            !state.aiTagSuggestionsEnabled -> null
            state.isLoadingTagSuggestions -> "looking for suggestions…"
            matchCount == 1 -> "1 preset match"
            else -> "$matchCount preset matches"
        }
    ).joinToString(" · ")

    OutlinedCard(
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .semantics {
                contentDescription = "${if (isExpanded) "Hide" else "Show"} ${title.lowercase()}: $summary"
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (isExpanded) OsmIcons.ChevronDown else OsmIcons.ChevronRight,
                contentDescription = null
            )
        }
    }
}

/** The pinned bar with the outcome of the last action, "Discard" and "Upload". */
@Composable
private fun ReviewActionBar(
    state: NoteReviewDetailUiState,
    note: VoiceNote,
    onApproveAndUploadClick: () -> Unit,
    onDiscardNoteClick: () -> Unit
) {
    val targetNoteId = state.targetExistingOsmNoteId
    val approveDescription = if (targetNoteId != null) {
        "Approve & Add Comment to OSM Note #$targetNoteId"
    } else {
        "Approve & Upload New OSM Note"
    }

    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            state.statusMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onDiscardNoteClick,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics {
                            contentDescription = "Discard staged voice note and delete audio file"
                        }
                ) {
                    Icon(OsmIcons.Delete, contentDescription = null)
                    Text(text = "Discard", modifier = Modifier.padding(start = 8.dp))
                }
                Button(
                    onClick = onApproveAndUploadClick,
                    enabled = !state.isSubmitting && !note.requiresManualPinPlacement && state.hasUploadableText,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics { contentDescription = approveDescription }
                ) {
                    Icon(OsmIcons.Upload, contentDescription = null)
                    Text(
                        text = if (targetNoteId != null) "Comment on #$targetNoteId" else "Upload",
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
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
    Card(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 4.dp, end = 12.dp)
        ) {
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.semantics {
                    contentDescription = if (playbackState.isPlaying) {
                        "Pause staged voice note audio"
                    } else {
                        "Play staged voice note audio"
                    }
                }
            ) {
                Icon(
                    imageVector = if (playbackState.isPlaying) OsmIcons.Pause else OsmIcons.Play,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            if (effectiveDuration > 0L) {
                Slider(
                    value = playbackState.currentPositionMillis.toFloat(),
                    onValueChange = { onSeekTo(it.toLong()) },
                    valueRange = 0f..effectiveDuration.toFloat(),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = "Scrub staged audio recording position" }
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            Text(
                text = "${formatElapsedTime(playbackState.currentPositionMillis)} / " +
                    formatElapsedTime(effectiveDuration),
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun NearbyOsmNotesWarningBanner(
    nearbyNotes: List<org.osm.voicenotes.core.model.NearbyOsmNote>,
    selectedExistingNoteId: Long?,
    onSelectExistingNote: (Long?) -> Unit
) {
    val extraColors = LocalOsmExtraColors.current
    Card(
        colors = CardDefaults.cardColors(
            containerColor = extraColors.warningContainer,
            contentColor = extraColors.onWarningContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Text(
                text = "Nearby Open OSM Notes (${nearbyNotes.size} within 150m) — Avoid Duplicates",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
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
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = nearby.initialCommentText,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onSelectExistingNote(if (isSelected) null else nearby.osmNoteId)
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = extraColors.onWarningContainer
                        ),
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
