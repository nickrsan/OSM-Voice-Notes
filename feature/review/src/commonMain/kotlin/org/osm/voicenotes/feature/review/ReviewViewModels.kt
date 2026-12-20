package org.osm.voicenotes.feature.review

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import org.osm.voicenotes.core.database.VoiceNoteRepository
import org.osm.voicenotes.core.model.CardinalDirection
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.VoiceHashtagParser
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.network.OsmNotesApiClient
import org.osm.voicenotes.core.platform.AudioFilePlayer
import org.osm.voicenotes.core.platform.AudioPlaybackState
import org.osm.voicenotes.core.platform.CaptureNotificationManager
import org.osm.voicenotes.core.platform.SettingsStorage
import org.osm.voicenotes.core.platform.VoiceCaptureEngine

/**
 * Filter tabs in the Staged Notes Queue screen (`StagedNotesListScreen`).
 */
enum class NotesQueueFilter(val displayName: String) {
    NEEDS_REVIEW("Needs Review"),
    QUEUED_OR_FAILED("Upload Queue"),
    UPLOADED_HISTORY("Uploaded")
}

/**
 * Builds the merged TalkBack / VoiceOver screen-reader announcement for a staged note card
 * in accordance with the accessibility specification.
 */
fun buildStagedNoteAccessibilityAnnouncement(
    note: VoiceNote,
    nearbyOpenNotesCount: Int = 0
): String {
    val accuracyPart = if (note.capturedLocation.isMissingFix) {
        "missing GPS fix, manual pin placement required"
    } else {
        "accuracy ${note.capturedLocation.accuracyMeters.toInt()} meters"
    }
    val audioPart = if (note.hasPlayableAudio) {
        "audio recording available"
    } else {
        "text only"
    }
    val nearbyPart = when (nearbyOpenNotesCount) {
        0 -> ""
        1 -> ", 1 nearby open OSM note"
        else -> ", $nearbyOpenNotesCount nearby open OSM notes"
    }
    return "Staged note (${note.status.name}), $accuracyPart, " +
        "transcription: ${note.editedText}, $audioPart$nearbyPart"
}

/**
 * UI state for `StagedNotesListScreen`.
 */
data class StagedNotesListUiState(
    val activeFilter: NotesQueueFilter = NotesQueueFilter.NEEDS_REVIEW,
    val allActiveNotes: List<VoiceNote> = emptyList(),
    val filteredNotes: List<VoiceNote> = emptyList(),
    val stagedNeedsReviewCount: Int = 0,
    val queuedForUploadCount: Int = 0,
    val uploadedCount: Int = 0,
    val activeEnvironment: OsmEnvironment = OsmEnvironment.SANDBOX
)

/**
 * ViewModel driving the Staged Notes Queue screen (`StagedNotesListScreen`).
 */
class StagedNotesListViewModel(
    private val repository: VoiceNoteRepository,
    private val settingsStorage: SettingsStorage,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val selectedFilter = MutableStateFlow(NotesQueueFilter.NEEDS_REVIEW)
    private val _uiState = MutableStateFlow(StagedNotesListUiState())
    val uiState: StateFlow<StagedNotesListUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            combine(
                repository.observeActiveNotes(),
                selectedFilter,
                settingsStorage.settings
            ) { notes, filter, settings ->
                val stagedCount = notes.count {
                    it.status == NoteStatus.STAGED_NEEDS_REVIEW || it.status == NoteStatus.CAPTURING
                }
                val queuedCount = notes.count {
                    it.status == NoteStatus.QUEUED_FOR_UPLOAD ||
                        it.status == NoteStatus.UPLOADING ||
                        it.status == NoteStatus.UPLOAD_FAILED
                }
                val uploadedCount = notes.count { it.status == NoteStatus.UPLOADED }

                val filtered = notes.filter { note ->
                    when (filter) {
                        NotesQueueFilter.NEEDS_REVIEW ->
                            note.status == NoteStatus.STAGED_NEEDS_REVIEW || note.status == NoteStatus.CAPTURING
                        NotesQueueFilter.QUEUED_OR_FAILED ->
                            note.status == NoteStatus.QUEUED_FOR_UPLOAD ||
                                note.status == NoteStatus.UPLOADING ||
                                note.status == NoteStatus.UPLOAD_FAILED
                        NotesQueueFilter.UPLOADED_HISTORY ->
                            note.status == NoteStatus.UPLOADED
                    }
                }

                StagedNotesListUiState(
                    activeFilter = filter,
                    allActiveNotes = notes,
                    filteredNotes = filtered,
                    stagedNeedsReviewCount = stagedCount,
                    queuedForUploadCount = queuedCount,
                    uploadedCount = uploadedCount,
                    activeEnvironment = settings.osmEnvironment
                )
            }.collect { state ->
                _uiState.value = state
            }
        }
    }

    fun selectFilter(filter: NotesQueueFilter) {
        selectedFilter.value = filter
    }
}

/**
 * UI state for the interactive Desk Review screen (`NoteReviewDetailScreen`).
 */
data class NoteReviewDetailUiState(
    val note: VoiceNote? = null,
    val editedText: String = "",
    val refinedLatitude: Double = 0.0,
    val refinedLongitude: Double = 0.0,
    val pinOffsetMeters: Double = 0.0,
    val extractedHashtags: List<String> = emptyList(),
    val nearbyOpenNotes: List<NearbyOsmNote> = emptyList(),
    val isLoadingNearbyNotes: Boolean = false,
    val targetExistingOsmNoteId: Long? = null,
    val audioPlaybackState: AudioPlaybackState = AudioPlaybackState(),
    val isSubmitting: Boolean = false,
    val lastSyncOutcome: SyncOutcome? = null,
    val isDiscarded: Boolean = false,
    val statusMessage: String? = null
) {
    val hasNearbyDuplicateWarning: Boolean
        get() = nearbyOpenNotes.isNotEmpty()

    val isCommentOnExistingMode: Boolean
        get() = targetExistingOsmNoteId != null
}

/**
 * ViewModel driving `NoteReviewDetailScreen`:
 * - Map pin dragging (`onPinDragged`) & "Reset to Original GPS" (`resetPinToOriginalGps`)
 * - Accessible 5-meter cardinal pin nudges (`nudgePin`)
 * - Nearby open OSM notes duplicate check & "Comment on Existing Note #ID" toggle (`selectTargetExistingOsmNote`)
 * - Audio playback & scrubbing (`toggleAudioPlayback`, `seekAudio`)
 * - Online/offline approval (`approveAndUpload`) & note discard (`discardNote`)
 */
class NoteReviewViewModel(
    private val repository: VoiceNoteRepository,
    private val osmApiClient: OsmNotesApiClient,
    private val audioFilePlayer: AudioFilePlayer,
    private val voiceCaptureEngine: VoiceCaptureEngine,
    private val notificationManager: CaptureNotificationManager,
    private val settingsStorage: SettingsStorage,
    private val syncApprovedNotesUseCase: SyncApprovedNotesUseCase,
    private val clock: Clock = Clock.System,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _uiState = MutableStateFlow(NoteReviewDetailUiState())
    val uiState: StateFlow<NoteReviewDetailUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            audioFilePlayer.playbackState.collect { playback ->
                _uiState.value = _uiState.value.copy(audioPlaybackState = playback)
            }
        }
    }

    /**
     * Loads a staged voice note by [noteId] and triggers a nearby open OSM notes query within 150m.
     */
    fun loadNote(noteId: String) {
        scope.launch {
            val loaded = repository.getNoteById(noteId) ?: return@launch
            val offset = GeoLocation.distanceMetersBetween(
                lat1 = loaded.capturedLocation.latitude,
                lon1 = loaded.capturedLocation.longitude,
                lat2 = loaded.refinedLatitude,
                lon2 = loaded.refinedLongitude
            )
            _uiState.value = NoteReviewDetailUiState(
                note = loaded,
                editedText = loaded.editedText,
                refinedLatitude = loaded.refinedLatitude,
                refinedLongitude = loaded.refinedLongitude,
                pinOffsetMeters = offset,
                extractedHashtags = VoiceHashtagParser.extractHashtags(loaded.editedText),
                targetExistingOsmNoteId = loaded.targetExistingOsmNoteId,
                audioPlaybackState = audioFilePlayer.playbackState.value,
                isLoadingNearbyNotes = !loaded.requiresManualPinPlacement
            )

            if (!loaded.requiresManualPinPlacement) {
                refreshNearbyOpenNotes(loaded.refinedLatitude, loaded.refinedLongitude)
            }
        }
    }

    /**
     * Updates the refined map pin coordinates when the user drags the MapLibre marker (`Scenario 2A`),
     * preserving `capturedLocation` unchanged.
     */
    fun onPinDragged(newLatitude: Double, newLongitude: Double) {
        val currentNote = _uiState.value.note ?: return
        val offset = GeoLocation.distanceMetersBetween(
            lat1 = currentNote.capturedLocation.latitude,
            lon1 = currentNote.capturedLocation.longitude,
            lat2 = newLatitude,
            lon2 = newLongitude
        )
        val updatedNote = currentNote.copy(
            refinedLatitude = newLatitude,
            refinedLongitude = newLongitude,
            updatedAt = clock.now()
        )
        _uiState.value = _uiState.value.copy(
            note = updatedNote,
            refinedLatitude = newLatitude,
            refinedLongitude = newLongitude,
            pinOffsetMeters = offset
        )
        scope.launch {
            repository.updateRefinedLocation(
                noteId = currentNote.id,
                refinedLatitude = newLatitude,
                refinedLongitude = newLongitude,
                updatedAt = updatedNote.updatedAt
            )
        }
    }

    /**
     * Accessible cardinal pin nudge (`Move Pin North / South / East / West by 5 meters`) (`Scenario 2C`).
     */
    fun nudgePin(direction: CardinalDirection, stepMeters: Double = 5.0) {
        val currentState = _uiState.value
        val (nudgedLat, nudgedLon) = GeoLocation.nudgeCoordinates(
            latitude = currentState.refinedLatitude,
            longitude = currentState.refinedLongitude,
            direction = direction,
            stepMeters = stepMeters
        )
        onPinDragged(nudgedLat, nudgedLon)
    }

    /**
     * Restores `refinedLatitude` and `refinedLongitude` to the original GPS `capturedLocation` (`Scenario 2A`).
     */
    fun resetPinToOriginalGps() {
        val currentNote = _uiState.value.note ?: return
        onPinDragged(
            newLatitude = currentNote.capturedLocation.latitude,
            newLongitude = currentNote.capturedLocation.longitude
        )
    }

    /**
     * Updates the user-edited note transcription and live-parses any spoken or `#` hashtags.
     */
    fun onEditedTextChanged(newText: String) {
        val normalized = VoiceHashtagParser.normalizeSpokenHashtags(newText)
        val hashtags = VoiceHashtagParser.extractHashtags(normalized)
        val currentNote = _uiState.value.note
        _uiState.value = _uiState.value.copy(
            editedText = normalized,
            extractedHashtags = hashtags,
            note = currentNote?.copy(editedText = normalized, extractedHashtags = hashtags)
        )
        if (currentNote != null) {
            scope.launch {
                repository.updateReviewContent(
                    noteId = currentNote.id,
                    editedText = normalized,
                    targetExistingOsmNoteId = _uiState.value.targetExistingOsmNoteId,
                    updatedAt = clock.now()
                )
            }
        }
    }

    /**
     * Switches between creating a new OSM Note (`targetExistingOsmNoteId = null`)
     * and appending a comment to an existing nearby open OSM Note (`Scenario 2B`).
     */
    fun selectTargetExistingOsmNote(osmNoteId: Long?) {
        val currentNote = _uiState.value.note ?: return
        _uiState.value = _uiState.value.copy(
            targetExistingOsmNoteId = osmNoteId,
            note = currentNote.copy(targetExistingOsmNoteId = osmNoteId)
        )
        scope.launch {
            repository.updateReviewContent(
                noteId = currentNote.id,
                editedText = _uiState.value.editedText,
                targetExistingOsmNoteId = osmNoteId,
                updatedAt = clock.now()
            )
        }
    }

    /**
     * Attaches an optional local follow-up reference photo path (`photoFilePath`) to the staged note.
     */
    fun attachReferencePhoto(photoPath: String) {
        val currentNote = _uiState.value.note ?: return
        val updated = currentNote.copy(photoFilePath = photoPath, updatedAt = clock.now())
        _uiState.value = _uiState.value.copy(note = updated)
        scope.launch {
            repository.upsertNote(updated)
        }
    }

    /**
     * Toggles playback of the staged `.m4a` voice recording.
     */
    fun toggleAudioPlayback() {
        val currentNote = _uiState.value.note ?: return
        val audioPath = currentNote.audioFilePath ?: return
        scope.launch {
            if (_uiState.value.audioPlaybackState.isPlaying) {
                audioFilePlayer.pause()
            } else {
                audioFilePlayer.play(
                    audioFilePath = audioPath,
                    totalDurationMillis = currentNote.audioDurationMillis
                )
            }
        }
    }

    fun seekAudio(positionMillis: Long) {
        scope.launch {
            audioFilePlayer.seekTo(positionMillis)
        }
    }

    /**
     * Approves the reviewed note for OpenStreetMap upload (`Scenario 3A` & `Scenario 3B`).
     * Persists any final edits/pin adjustments, transitions to `QUEUED_FOR_UPLOAD`,
     * and invokes [SyncApprovedNotesUseCase].
     */
    fun approveAndUpload(isOnline: Boolean = true) {
        val currentNote = _uiState.value.note ?: return
        scope.launch {
            _uiState.value = _uiState.value.copy(isSubmitting = true, statusMessage = null)
            audioFilePlayer.stop()

            val updatedNote = currentNote.copy(
                refinedLatitude = _uiState.value.refinedLatitude,
                refinedLongitude = _uiState.value.refinedLongitude,
                editedText = _uiState.value.editedText,
                extractedHashtags = _uiState.value.extractedHashtags,
                targetExistingOsmNoteId = _uiState.value.targetExistingOsmNoteId,
                status = NoteStatus.QUEUED_FOR_UPLOAD,
                updatedAt = clock.now()
            )
            repository.upsertNote(updatedNote)

            val outcome = syncApprovedNotesUseCase.syncSingleNote(
                noteId = updatedNote.id,
                isOnline = isOnline
            )
            val refreshedNote = repository.getNoteById(updatedNote.id)
            val statusMessage = when (outcome) {
                is SyncOutcome.Uploaded ->
                    if (outcome.wasCommentOnExistingNote) {
                        "Comment added to OSM Note #${outcome.remoteOsmNoteId}. Local audio cleaned up."
                    } else {
                        "Uploaded as OSM Note #${outcome.remoteOsmNoteId}. Local audio cleaned up."
                    }
                is SyncOutcome.QueuedOffline -> outcome.reason
                is SyncOutcome.RequiresAuthentication -> outcome.message
                is SyncOutcome.RetriableFailure -> outcome.message
                is SyncOutcome.PermanentFailure -> outcome.message
            }

            _uiState.value = _uiState.value.copy(
                note = refreshedNote,
                isSubmitting = false,
                lastSyncOutcome = outcome,
                statusMessage = statusMessage
            )
        }
    }

    /**
     * Discards the staged note, deletes its local `.m4a` audio recording from disk,
     * and removes any staged notification.
     */
    fun discardNote() {
        val currentNote = _uiState.value.note ?: return
        scope.launch {
            audioFilePlayer.stop()
            currentNote.audioFilePath?.let { path ->
                voiceCaptureEngine.deleteAudioFile(path)
            }
            repository.markDiscarded(noteId = currentNote.id, updatedAt = clock.now())
            notificationManager.cancelNoteNotification(currentNote.id)
            _uiState.value = _uiState.value.copy(
                note = repository.getNoteById(currentNote.id),
                isDiscarded = true,
                statusMessage = "Note discarded and local audio deleted."
            )
        }
    }

    private suspend fun refreshNearbyOpenNotes(latitude: Double, longitude: Double) {
        val settings = settingsStorage.settings.value
        val result = osmApiClient.fetchNearbyOpenNotes(
            latitude = latitude,
            longitude = longitude,
            radiusMeters = settings.nearbyNotesRadiusMeters,
            environment = settings.osmEnvironment
        )
        result.onSuccess { notes ->
            _uiState.value = _uiState.value.copy(
                nearbyOpenNotes = notes,
                isLoadingNearbyNotes = false
            )
        }.onFailure {
            _uiState.value = _uiState.value.copy(
                isLoadingNearbyNotes = false
            )
        }
    }
}
