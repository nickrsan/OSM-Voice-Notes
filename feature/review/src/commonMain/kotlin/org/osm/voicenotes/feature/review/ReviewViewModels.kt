package org.osm.voicenotes.feature.review

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import org.osm.voicenotes.core.model.NearbyOsmElement
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmPresetAndWikiCatalog
import org.osm.voicenotes.core.model.OsmTag
import org.osm.voicenotes.core.model.TagChangesetUploadResult
import org.osm.voicenotes.core.model.TagSuggestionBundle
import org.osm.voicenotes.core.model.TagUploadNoteDisposition
import org.osm.voicenotes.core.model.TagUploadTarget
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceHashtagParser
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.network.OsmElementApiClient
import org.osm.voicenotes.core.network.OsmNotesApiClient
import org.osm.voicenotes.core.platform.AudioFilePlayer
import org.osm.voicenotes.core.platform.AudioPlaybackState
import org.osm.voicenotes.core.platform.CaptureNotificationManager
import org.osm.voicenotes.core.platform.OnDeviceTagSuggestionEngine
import org.osm.voicenotes.core.platform.SecureAuthStorage
import org.osm.voicenotes.core.platform.SettingsStorage
import org.osm.voicenotes.core.platform.TranscriptionScheduler
import org.osm.voicenotes.core.platform.VoiceCaptureEngine

/**
 * Filter tabs in the Staged Notes Queue screen (`StagedNotesListScreen`).
 */
enum class NotesQueueFilter(val displayName: String) {
    NEEDS_REVIEW("To review"),
    QUEUED_OR_FAILED("Queued"),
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
        "transcription: ${note.displayText}, $audioPart$nearbyPart"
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
    val aiTagSuggestionsEnabled: Boolean = false,
    val isLoadingTagSuggestions: Boolean = false,
    val tagSuggestionBundles: List<TagSuggestionBundle> = emptyList(),
    val selectedTags: Map<String, String> = emptyMap(),
    val nearbyOsmElements: List<NearbyOsmElement> = emptyList(),
    val selectedTagUploadTarget: TagUploadTarget? = null,
    val selectedTagUploadDisposition: TagUploadNoteDisposition = TagUploadNoteDisposition.RESOLVE_WHOLE_NOTE,
    val lastTagChangesetResult: TagChangesetUploadResult? = null,
    val isSubmitting: Boolean = false,
    val lastSyncOutcome: SyncOutcome? = null,
    val isDiscarded: Boolean = false,
    val statusMessage: String? = null
) {
    val hasNearbyDuplicateWarning: Boolean
        get() = nearbyOpenNotes.isNotEmpty()

    val isCommentOnExistingMode: Boolean
        get() = targetExistingOsmNoteId != null

    /** A note needs real text before it can be sent to OpenStreetMap. */
    val hasUploadableText: Boolean
        get() = editedText.isNotBlank() && editedText != VoiceNote.FALLBACK_AUDIO_ONLY_TEXT

    /** Offered when there is a recording but no text, and nothing is already working on it. */
    val canTranscribeAgain: Boolean
        get() = !hasUploadableText &&
            note?.hasPlayableAudio == true &&
            note.transcriptionStatus != TranscriptionStatus.PENDING
}

/**
 * ViewModel driving `NoteReviewDetailScreen`:
 * - Map pin dragging (`onPinDragged`) & "Reset to Original GPS" (`resetPinToOriginalGps`)
 * - Accessible 5-meter cardinal pin nudges (`nudgePin`)
 * - Nearby open OSM notes duplicate check & "Comment on Existing Note #ID" toggle (`selectTargetExistingOsmNote`)
 * - Audio playback & scrubbing (`toggleAudioPlayback`, `seekAudio`)
 * - Optional On-Device AI Tagging Suggestions with `wiki.openstreetmap.org` guidance,
 *   target selection (`CreateNewNode` vs. `AttachToExistingElement` on `Node`/`Way`/`Relation`),
 *   and per-note disposition (`RESOLVE_WHOLE_NOTE`, `KEEP_LOCAL_NOTE`, `UPLOAD_REMOTE_NOTE_TOO`)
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
    private val osmElementApiClient: OsmElementApiClient? = null,
    private val tagSuggestionEngine: OnDeviceTagSuggestionEngine? = null,
    private val authStorage: SecureAuthStorage? = null,
    private val transcriptionScheduler: TranscriptionScheduler? = null,
    private val clock: Clock = Clock.System,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _uiState = MutableStateFlow(NoteReviewDetailUiState())
    val uiState: StateFlow<NoteReviewDetailUiState> = _uiState.asStateFlow()

    /** Watches the open note, so that a transcript arriving in the background is shown. */
    private var noteObservation: Job? = null

    init {
        scope.launch {
            audioFilePlayer.playbackState.collect { playback ->
                _uiState.value = _uiState.value.copy(audioPlaybackState = playback)
            }
        }
        scope.launch {
            settingsStorage.settings.collect { settings ->
                val previousEnabled = _uiState.value.aiTagSuggestionsEnabled
                _uiState.value = _uiState.value.copy(
                    aiTagSuggestionsEnabled = settings.aiTagSuggestionsEnabled
                )
                if (!previousEnabled && settings.aiTagSuggestionsEnabled && _uiState.value.note != null) {
                    refreshAiTagSuggestionsAndNearbyElements(
                        noteText = _uiState.value.editedText,
                        latitude = _uiState.value.refinedLatitude,
                        longitude = _uiState.value.refinedLongitude
                    )
                } else if (!settings.aiTagSuggestionsEnabled) {
                    _uiState.value = _uiState.value.copy(
                        tagSuggestionBundles = emptyList(),
                        selectedTags = emptyMap(),
                        nearbyOsmElements = emptyList(),
                        isLoadingTagSuggestions = false
                    )
                }
            }
        }
    }

    /**
     * Loads a staged voice note by [noteId], triggers a nearby open OSM notes query within 150m,
     * and (if `aiTagSuggestionsEnabled == true`) generates on-device AI tag suggestions and queries
     * nearby OSM `Node`/`Way`/`Relation` elements.
     */
    fun loadNote(noteId: String) {
        noteObservation?.cancel()
        noteObservation = scope.launch {
            val loaded = repository.getNoteById(noteId) ?: return@launch
            val settings = settingsStorage.settings.value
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
                aiTagSuggestionsEnabled = settings.aiTagSuggestionsEnabled,
                selectedTagUploadTarget = TagUploadTarget.CreateNewNode(
                    latitude = loaded.refinedLatitude,
                    longitude = loaded.refinedLongitude
                ),
                selectedTagUploadDisposition = TagUploadNoteDisposition.RESOLVE_WHOLE_NOTE,
                isLoadingNearbyNotes = !loaded.requiresManualPinPlacement,
                isLoadingTagSuggestions = settings.aiTagSuggestionsEnabled
            )

            // Observe before the slower network lookups, so that no transcript is missed.
            launch {
                repository.observeNoteById(noteId).collect { stored ->
                    if (stored != null) applyTranscriptionUpdate(stored)
                }
            }

            if (!loaded.requiresManualPinPlacement) {
                refreshNearbyOpenNotes(loaded.refinedLatitude, loaded.refinedLongitude)
            }
            if (settings.aiTagSuggestionsEnabled) {
                refreshAiTagSuggestionsAndNearbyElements(
                    noteText = _uiState.value.editedText,
                    latitude = loaded.refinedLatitude,
                    longitude = loaded.refinedLongitude
                )
            }
        }
    }

    /**
     * Copies only what transcription changes into the open note. Other fields may hold newer,
     * not yet saved, user input. Without this, approving would write the old state back.
     */
    private fun applyTranscriptionUpdate(stored: VoiceNote) {
        val current = _uiState.value
        val shown = current.note ?: return
        if (shown.id != stored.id || shown.transcriptionStatus == stored.transcriptionStatus) return

        val text = current.editedText.ifBlank { stored.editedText }
        val hashtags = VoiceHashtagParser.extractHashtags(text)
        _uiState.value = current.copy(
            note = shown.copy(
                transcriptionStatus = stored.transcriptionStatus,
                rawTranscription = stored.rawTranscription,
                lastErrorMessage = stored.lastErrorMessage,
                editedText = text,
                extractedHashtags = hashtags
            ),
            editedText = text,
            extractedHashtags = hashtags
        )
        if (text != current.editedText) regenerateTagSuggestions()
    }

    /** Queues the recording for transcription again. */
    fun transcribeAgain() {
        val currentNote = _uiState.value.note ?: return
        val scheduler = transcriptionScheduler ?: return
        if (!_uiState.value.canTranscribeAgain) return
        scope.launch {
            repository.applyTranscriptionResult(
                noteId = currentNote.id,
                rawTranscription = currentNote.rawTranscription,
                status = TranscriptionStatus.PENDING,
                updatedAt = clock.now()
            )
            // Clear the reason of the previous failure.
            repository.updateStatus(currentNote.id, currentNote.status, null, clock.now())
            scheduler.enqueue(currentNote.id)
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
        val updatedTarget = when (val currentTarget = _uiState.value.selectedTagUploadTarget) {
            is TagUploadTarget.CreateNewNode, null ->
                TagUploadTarget.CreateNewNode(latitude = newLatitude, longitude = newLongitude)
            is TagUploadTarget.AttachToExistingElement -> currentTarget
        }
        _uiState.value = _uiState.value.copy(
            note = updatedNote,
            refinedLatitude = newLatitude,
            refinedLongitude = newLongitude,
            pinOffsetMeters = offset,
            selectedTagUploadTarget = updatedTarget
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
        if (!_uiState.value.hasUploadableText) {
            _uiState.value = _uiState.value.copy(statusMessage = "Add text to the note before uploading it.")
            return
        }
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

    /**
     * Re-runs on-device AI tag suggestion generation and refreshes nearby OSM elements.
     */
    fun regenerateTagSuggestions() {
        if (!settingsStorage.settings.value.aiTagSuggestionsEnabled) return
        scope.launch {
            refreshAiTagSuggestionsAndNearbyElements(
                noteText = _uiState.value.editedText,
                latitude = _uiState.value.refinedLatitude,
                longitude = _uiState.value.refinedLongitude
            )
        }
    }

    /**
     * Selects all tags from a suggested [TagSuggestionBundle] preset.
     */
    fun selectPresetBundle(bundle: TagSuggestionBundle) {
        _uiState.value = _uiState.value.copy(
            selectedTags = bundle.suggestedTags.associate { it.key to it.value }
        )
    }

    /**
     * Toggles an individual suggested [OsmTag] on or off in the reviewer's selection.
     */
    fun toggleSuggestedTag(tag: OsmTag) {
        val updated = _uiState.value.selectedTags.toMutableMap()
        if (updated[tag.key] == tag.value) {
            updated.remove(tag.key)
        } else {
            updated[tag.key] = tag.value
        }
        _uiState.value = _uiState.value.copy(selectedTags = updated)
    }

    /**
     * Adds or updates a custom `key=value` tag in the reviewer's selection.
     */
    fun addOrUpdateCustomTag(key: String, value: String) {
        val cleanKey = key.trim()
        val cleanValue = value.trim()
        if (cleanKey.isBlank() || cleanValue.isBlank()) return
        val updated = _uiState.value.selectedTags.toMutableMap()
        updated[cleanKey] = cleanValue
        _uiState.value = _uiState.value.copy(selectedTags = updated)
    }

    /**
     * Removes a tag by [key] from the reviewer's selected tags.
     */
    fun removeSelectedTag(key: String) {
        val updated = _uiState.value.selectedTags.toMutableMap()
        updated.remove(key)
        _uiState.value = _uiState.value.copy(selectedTags = updated)
    }

    /**
     * Sets the tag upload target to create a new point (`Node`) at the current refined pin coordinates.
     */
    fun selectTagUploadTargetNewNode() {
        _uiState.value = _uiState.value.copy(
            selectedTagUploadTarget = TagUploadTarget.CreateNewNode(
                latitude = _uiState.value.refinedLatitude,
                longitude = _uiState.value.refinedLongitude
            )
        )
    }

    /**
     * Sets the tag upload target to attach tags to an existing nearby OpenStreetMap
     * `Node`, `Way`, or `Relation`.
     */
    fun selectTagUploadTargetExistingElement(element: NearbyOsmElement) {
        _uiState.value = _uiState.value.copy(
            selectedTagUploadTarget = TagUploadTarget.AttachToExistingElement(element)
        )
    }

    /**
     * Selects the per-note disposition after uploading tag suggestions:
     * - [TagUploadNoteDisposition.RESOLVE_WHOLE_NOTE]
     * - [TagUploadNoteDisposition.KEEP_LOCAL_NOTE]
     * - [TagUploadNoteDisposition.UPLOAD_REMOTE_NOTE_TOO]
     */
    fun selectTagUploadDisposition(disposition: TagUploadNoteDisposition) {
        _uiState.value = _uiState.value.copy(selectedTagUploadDisposition = disposition)
    }

    /**
     * Uploads the user-selected OpenStreetMap tags (`selectedTags`) to the chosen
     * [TagUploadTarget] (either a new point `Node` or an existing `Node`/`Way`/`Relation`)
     * via an OpenStreetMap API v0.6 Changeset, and then applies the user's per-note
     * [TagUploadNoteDisposition] choice.
     */
    fun uploadSelectedTags(isOnline: Boolean = true) {
        val currentNote = _uiState.value.note ?: return
        val tagsToUpload = _uiState.value.selectedTags
        if (tagsToUpload.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                statusMessage = "Select at least one OpenStreetMap key=value tag before uploading."
            )
            return
        }

        val elementClient = osmElementApiClient
        if (elementClient == null) {
            _uiState.value = _uiState.value.copy(
                statusMessage = "OSM Element API client is not configured."
            )
            return
        }

        val environment = settingsStorage.settings.value.osmEnvironment
        val accessToken = authStorage?.currentProfile?.value?.accessTokenFor(environment)
        if (accessToken == null) {
            _uiState.value = _uiState.value.copy(
                statusMessage = "Sign in to ${environment.displayName} (with write_api scope) to upload tags."
            )
            return
        }

        val target = _uiState.value.selectedTagUploadTarget
            ?: TagUploadTarget.CreateNewNode(
                latitude = _uiState.value.refinedLatitude,
                longitude = _uiState.value.refinedLongitude
            )

        if (target is TagUploadTarget.CreateNewNode && currentNote.requiresManualPinPlacement) {
            _uiState.value = _uiState.value.copy(
                statusMessage = "Place the map pin at valid coordinates before creating a new OpenStreetMap point."
            )
            return
        }

        val disposition = _uiState.value.selectedTagUploadDisposition
        val settings = settingsStorage.settings.value

        scope.launch {
            _uiState.value = _uiState.value.copy(isSubmitting = true, statusMessage = null)
            audioFilePlayer.stop()

            val commentText = "OpenStreetMap Voice Note tags: ${_uiState.value.editedText.take(180)}"
            val changesetResult = elementClient.uploadTagChangeset(
                target = target,
                tagsToApply = tagsToUpload,
                changesetComment = commentText,
                accessToken = accessToken,
                environment = environment
            )

            changesetResult.onSuccess { uploadedChangeset ->
                when (disposition) {
                    TagUploadNoteDisposition.RESOLVE_WHOLE_NOTE -> {
                        val shouldDeleteAudio = !settings.retainAudioAfterUpload
                        if (shouldDeleteAudio) {
                            currentNote.audioFilePath?.let { path ->
                                voiceCaptureEngine.deleteAudioFile(path)
                            }
                        }
                        repository.markUploaded(
                            noteId = currentNote.id,
                            uploadedOsmNoteId = uploadedChangeset.changesetId,
                            clearAudioPath = shouldDeleteAudio,
                            uploadedAt = clock.now()
                        )
                        notificationManager.cancelNoteNotification(currentNote.id)
                        val refreshed = repository.getNoteById(currentNote.id)
                        _uiState.value = _uiState.value.copy(
                            note = refreshed,
                            isSubmitting = false,
                            lastTagChangesetResult = uploadedChangeset,
                            statusMessage = "Uploaded tags to ${uploadedChangeset.elementType.displayLabel} #${uploadedChangeset.elementId} (Changeset #${uploadedChangeset.changesetId}). Note resolved and local audio cleaned up."
                        )
                    }

                    TagUploadNoteDisposition.KEEP_LOCAL_NOTE -> {
                        val updatedLocalNote = currentNote.copy(
                            refinedLatitude = _uiState.value.refinedLatitude,
                            refinedLongitude = _uiState.value.refinedLongitude,
                            editedText = _uiState.value.editedText,
                            extractedHashtags = _uiState.value.extractedHashtags,
                            status = NoteStatus.STAGED_NEEDS_REVIEW,
                            updatedAt = clock.now()
                        )
                        repository.upsertNote(updatedLocalNote)
                        val refreshed = repository.getNoteById(currentNote.id)
                        _uiState.value = _uiState.value.copy(
                            note = refreshed,
                            isSubmitting = false,
                            lastTagChangesetResult = uploadedChangeset,
                            statusMessage = "Uploaded tags to ${uploadedChangeset.elementType.displayLabel} #${uploadedChangeset.elementId} (Changeset #${uploadedChangeset.changesetId}). Voice note kept staged locally."
                        )
                    }

                    TagUploadNoteDisposition.UPLOAD_REMOTE_NOTE_TOO -> {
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
                        val noteSyncOutcome = syncApprovedNotesUseCase.syncSingleNote(
                            noteId = updatedNote.id,
                            isOnline = isOnline
                        )
                        val refreshed = repository.getNoteById(updatedNote.id)
                        val combinedMsg = when (noteSyncOutcome) {
                            is SyncOutcome.Uploaded ->
                                "Uploaded tags to ${uploadedChangeset.elementType.displayLabel} #${uploadedChangeset.elementId} (Changeset #${uploadedChangeset.changesetId}) AND uploaded remote OSM Note #${noteSyncOutcome.remoteOsmNoteId}."
                            is SyncOutcome.QueuedOffline ->
                                "Uploaded tags (Changeset #${uploadedChangeset.changesetId}); remote note queued for upload."
                            else ->
                                "Uploaded tags (Changeset #${uploadedChangeset.changesetId}), but remote note upload reported: $noteSyncOutcome"
                        }
                        _uiState.value = _uiState.value.copy(
                            note = refreshed,
                            isSubmitting = false,
                            lastTagChangesetResult = uploadedChangeset,
                            lastSyncOutcome = noteSyncOutcome,
                            statusMessage = combinedMsg
                        )
                    }
                }
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    statusMessage = "Tag upload failed: ${error.message}"
                )
            }
        }
    }

    private suspend fun refreshAiTagSuggestionsAndNearbyElements(
        noteText: String,
        latitude: Double,
        longitude: Double
    ) {
        val settings = settingsStorage.settings.value
        if (!settings.aiTagSuggestionsEnabled) return

        _uiState.value = _uiState.value.copy(isLoadingTagSuggestions = true)

        val nearbyElements = if (_uiState.value.note?.requiresManualPinPlacement == false) {
            osmElementApiClient?.fetchNearbyElements(
                latitude = latitude,
                longitude = longitude,
                radiusMeters = 60.0,
                environment = settings.osmEnvironment
            )?.getOrDefault(emptyList()) ?: emptyList()
        } else {
            emptyList()
        }

        val bundles = if (tagSuggestionEngine != null) {
            tagSuggestionEngine.suggestTags(
                noteText = noteText,
                nearbyElements = nearbyElements,
                mode = settings.onDeviceAiModelMode
            ).getOrElse {
                OsmPresetAndWikiCatalog.generateTagSuggestionBundles(
                    noteText = noteText,
                    nearbyElements = nearbyElements
                )
            }
        } else {
            OsmPresetAndWikiCatalog.generateTagSuggestionBundles(
                noteText = noteText,
                nearbyElements = nearbyElements
            )
        }

        val initialSelectedTags = if (_uiState.value.selectedTags.isEmpty() && bundles.isNotEmpty()) {
            bundles.first().suggestedTags.associate { it.key to it.value }
        } else {
            _uiState.value.selectedTags
        }

        _uiState.value = _uiState.value.copy(
            isLoadingTagSuggestions = false,
            nearbyOsmElements = nearbyElements,
            tagSuggestionBundles = bundles,
            selectedTags = initialSelectedTags
        )
    }
}
