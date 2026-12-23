package org.osm.voicenotes.core.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.database.VoiceNoteRepository
import org.osm.voicenotes.core.model.AppSettings
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmElement
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.OnDeviceAiModelMode
import org.osm.voicenotes.core.model.OsmElementType
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmOAuthClientIds
import org.osm.voicenotes.core.model.OsmPresetAndWikiCatalog
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.TagChangesetUploadResult
import org.osm.voicenotes.core.model.TagSuggestionBundle
import org.osm.voicenotes.core.model.TagUploadTarget
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceHashtagParser
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.network.OsmElementApiClient
import org.osm.voicenotes.core.network.OsmNotesApiClient
import org.osm.voicenotes.core.network.OsmOAuthClient
import org.osm.voicenotes.core.platform.AudioFilePlayer
import org.osm.voicenotes.core.platform.AudioPlaybackState
import org.osm.voicenotes.core.platform.BackgroundSyncScheduler
import org.osm.voicenotes.core.platform.CaptureCue
import org.osm.voicenotes.core.platform.CaptureNotificationManager
import org.osm.voicenotes.core.platform.CapturePermissionController
import org.osm.voicenotes.core.platform.CapturePermissionStatus
import org.osm.voicenotes.core.platform.DiagnosticLogStore
import org.osm.voicenotes.core.platform.HapticFeedbackController
import org.osm.voicenotes.core.platform.LocationProvider
import org.osm.voicenotes.core.platform.LogEntry
import org.osm.voicenotes.core.platform.OnDeviceAiRuntimeStatus
import org.osm.voicenotes.core.platform.OnDeviceTagSuggestionEngine
import org.osm.voicenotes.core.platform.SecureAuthStorage
import org.osm.voicenotes.core.platform.SettingsStorage
import org.osm.voicenotes.core.platform.SpeechTranscriber
import org.osm.voicenotes.core.platform.TranscriptionResult
import org.osm.voicenotes.core.platform.TranscriptionScheduler
import org.osm.voicenotes.core.platform.VoiceCaptureEngine
import org.osm.voicenotes.core.platform.VoiceCaptureEvent

/**
 * Deterministic fake [LocationProvider] for unit and integration tests.
 * Supports initial GPS fix results, timeouts/failures, and streaming improved fixes during a capture window.
 */
class FakeLocationProvider(
    var initialFixResult: Result<GeoLocation> = Result.success(
        GeoLocation(
            latitude = 47.6062,
            longitude = -122.3321,
            accuracyMeters = 8.0f,
            bearingDegrees = 90.0f,
            speedMetersPerSecond = 2.5f,
            capturedAt = Instant.fromEpochMilliseconds(1_735_000_000_000L)
        )
    )
) : LocationProvider {
    private val windowFixesFlow = MutableSharedFlow<GeoLocation>(replay = 4, extraBufferCapacity = 8)
    var captureInvocations: Int = 0
        private set

    override suspend fun captureCurrentLocation(timeoutMillis: Long): Result<GeoLocation> {
        captureInvocations++
        return initialFixResult
    }

    override fun observeCaptureWindowLocations(): Flow<GeoLocation> = windowFixesFlow.asSharedFlow()

    suspend fun emitCaptureWindowLocation(location: GeoLocation) {
        windowFixesFlow.emit(location)
    }
}

/**
 * Deterministic fake [VoiceCaptureEngine] for simulating in-app audio recording + SpeechRecognizer events
 * and verifying post-upload / post-discard `.m4a` file deletion.
 */
class FakeVoiceCaptureEngine : VoiceCaptureEngine {
    private val eventsFlow = MutableSharedFlow<VoiceCaptureEvent>(replay = 8, extraBufferCapacity = 16)
    val deletedAudioFilePaths = mutableListOf<String>()
    var activeSessionNoteId: String? = null
        private set
    var stopInvocations: Int = 0
        private set
    var cancelInvocations: Int = 0
        private set

    override fun startCaptureSession(noteId: String): Flow<VoiceCaptureEvent> {
        activeSessionNoteId = noteId
        return eventsFlow.asSharedFlow()
    }

    override suspend fun stopCaptureSession() {
        stopInvocations++
    }

    override suspend fun cancelCaptureSession() {
        cancelInvocations++
    }

    override suspend fun deleteAudioFile(audioFilePath: String): Boolean {
        deletedAudioFilePaths.add(audioFilePath)
        return true
    }

    suspend fun emitEvent(event: VoiceCaptureEvent) {
        eventsFlow.emit(event)
    }
}

/**
 * Deterministic fake [CapturePermissionController]. [grantedOnRequest] is what the user
 * "answers" in the permission dialogs.
 */
class FakeCapturePermissionController(
    var grantedOnRequest: CapturePermissionStatus = CapturePermissionStatus(
        microphoneGranted = true,
        locationGranted = true,
        notificationsGranted = true
    )
) : CapturePermissionController {
    private val _status = MutableStateFlow(
        CapturePermissionStatus(
            microphoneGranted = false,
            locationGranted = false,
            notificationsGranted = false
        )
    )
    override val status: StateFlow<CapturePermissionStatus> = _status.asStateFlow()

    var requestInvocations: Int = 0
        private set
    var openSettingsInvocations: Int = 0
        private set

    /** Sets what is already granted, without a dialog. */
    fun setStatus(status: CapturePermissionStatus) {
        _status.value = status
    }

    override suspend fun requestCapturePermissions(): CapturePermissionStatus {
        requestInvocations++
        _status.value = grantedOnRequest
        return grantedOnRequest
    }

    override fun openAppPermissionSettings() {
        openSettingsInvocations++
    }
}

/**
 * Deterministic fake [AudioFilePlayer] for testing review screen audio playback & scrubbing.
 */
class FakeAudioFilePlayer : AudioFilePlayer {
    private val _playbackState = MutableStateFlow(AudioPlaybackState())
    override val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

    override suspend fun play(audioFilePath: String, totalDurationMillis: Long?) {
        _playbackState.value = AudioPlaybackState(
            activeAudioFilePath = audioFilePath,
            isPlaying = true,
            currentPositionMillis = 0L,
            durationMillis = totalDurationMillis ?: 5_000L
        )
    }

    override suspend fun pause() {
        _playbackState.value = _playbackState.value.copy(isPlaying = false)
    }

    override suspend fun seekTo(positionMillis: Long) {
        _playbackState.value = _playbackState.value.copy(currentPositionMillis = positionMillis)
    }

    override suspend fun stop() {
        _playbackState.value = AudioPlaybackState()
    }
}

/**
 * Deterministic fake [CaptureNotificationManager] recording all staged notifications and cancellations.
 */
class FakeCaptureNotificationManager : CaptureNotificationManager {
    val postedNotifications = mutableListOf<VoiceNote>()
    val cancelledNoteIds = mutableListOf<String>()

    override suspend fun postNoteStagedNotification(note: VoiceNote) {
        postedNotifications.add(note)
    }

    override suspend fun cancelNoteNotification(noteId: String) {
        cancelledNoteIds.add(noteId)
    }
}

/**
 * Deterministic fake [HapticFeedbackController] recording all eyes-free haptic/audio cues.
 */
class FakeHapticFeedbackController : HapticFeedbackController {
    val recordedCues = mutableListOf<CaptureCue>()

    override fun performCue(cue: CaptureCue) {
        recordedCues.add(cue)
    }
}

/**
 * Deterministic fake [BackgroundSyncScheduler] tracking background work enqueue requests.
 */
class FakeBackgroundSyncScheduler : BackgroundSyncScheduler {
    var enqueueCount: Int = 0
        private set

    override fun enqueuePendingUploads() {
        enqueueCount++
    }
}

/**
 * In-memory [DiagnosticLogStore] for asserting what was logged and how the log is exported.
 */
class RecordingDiagnosticLogStore : DiagnosticLogStore {
    val entries = mutableListOf<LogEntry>()

    /** Path reported by [exportToFile]; no file is created. */
    var exportPath: String = "/fake/diagnostics_export/log.txt"

    /** When set, [exportToFile] throws it, to exercise error handling. */
    var exportFailure: Throwable? = null

    /** All logged messages joined together, convenient for "never contains" assertions. */
    val allText: String
        get() = entries.joinToString("\n") { it.message }

    override fun write(entry: LogEntry) {
        entries.add(entry)
    }

    override suspend fun readRecentEntries(maxEntries: Int): List<LogEntry> = entries.takeLast(maxEntries)

    override suspend fun exportToFile(): String {
        exportFailure?.let { throw it }
        return exportPath
    }

    override suspend fun clear() {
        entries.clear()
    }
}

/**
 * Deterministic fake [SecureAuthStorage] for testing OAuth 2.0 PKCE state and authenticated uploads.
 */
class FakeSecureAuthStorage(
    initialProfile: OsmUserProfile? = null
) : SecureAuthStorage {
    private val _currentProfile = MutableStateFlow(initialProfile)
    override val currentProfile: StateFlow<OsmUserProfile?> = _currentProfile.asStateFlow()
    private val pendingVerifiers = mutableMapOf<String, Pair<String, OsmEnvironment>>()

    override suspend fun saveProfile(profile: OsmUserProfile) {
        _currentProfile.value = profile
    }

    override suspend fun clearProfile() {
        _currentProfile.value = null
    }

    override suspend fun savePendingPkceVerifier(
        state: String,
        codeVerifier: String,
        environment: OsmEnvironment
    ) {
        pendingVerifiers[state] = codeVerifier to environment
    }

    override suspend fun consumePendingPkceVerifier(state: String): Pair<String, OsmEnvironment>? {
        return pendingVerifiers.remove(state)
    }
}

/**
 * Deterministic fake [SettingsStorage] for testing user settings.
 */
class FakeSettingsStorage(
    initialSettings: AppSettings = AppSettings()
) : SettingsStorage {
    private val _settings = MutableStateFlow(initialSettings)
    override val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        _settings.value = transform(_settings.value)
    }
}

/**
 * Deterministic fake [OsmNotesApiClient] for testing nearby open OSM notes and note/comment creation.
 */
class FakeOsmNotesApiClient : OsmNotesApiClient {
    var nearbyNotesResult: Result<List<NearbyOsmNote>> = Result.success(emptyList())
    var createNoteResult: Result<Long> = Result.success(500_001L)
    var commentOnNoteResult: Result<Long> = Result.success(500_002L)

    data class CreatedNoteCall(
        val latitude: Double,
        val longitude: Double,
        val text: String,
        val accessToken: String?,
        val environment: OsmEnvironment
    )

    data class CommentNoteCall(
        val osmNoteId: Long,
        val text: String,
        val accessToken: String?,
        val environment: OsmEnvironment
    )

    val createNoteCalls = mutableListOf<CreatedNoteCall>()
    val commentNoteCalls = mutableListOf<CommentNoteCall>()

    override suspend fun fetchNearbyOpenNotes(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        environment: OsmEnvironment
    ): Result<List<NearbyOsmNote>> = nearbyNotesResult

    override suspend fun createNote(
        latitude: Double,
        longitude: Double,
        text: String,
        accessToken: String?,
        environment: OsmEnvironment
    ): Result<Long> {
        createNoteCalls.add(CreatedNoteCall(latitude, longitude, text, accessToken, environment))
        return createNoteResult
    }

    override suspend fun commentOnNote(
        osmNoteId: Long,
        text: String,
        accessToken: String?,
        environment: OsmEnvironment
    ): Result<Long> {
        commentNoteCalls.add(CommentNoteCall(osmNoteId, text, accessToken, environment))
        return commentOnNoteResult
    }
}

/**
 * Deterministic fake [OsmOAuthClient] for testing OAuth 2.0 PKCE login ViewModels.
 */
class FakeOsmOAuthClient : OsmOAuthClient {
    var callbackResult: Result<OsmUserProfile> = Result.success(
        OsmUserProfile(
            osmUserId = 1001L,
            displayName = "mapper_jane",
            avatarUrl = "https://www.openstreetmap.org/assets/avatar.png",
            environment = OsmEnvironment.SANDBOX,
            accessToken = "sandbox_oauth_token_123",
            authenticatedAt = Instant.fromEpochMilliseconds(1_735_000_000_000L)
        )
    )

    override suspend fun buildAuthorizationRequestUrl(
        clientId: String,
        redirectUri: String,
        environment: OsmEnvironment
    ): String = "${environment.oauthAuthorizeUrl}?client_id=$clientId&redirect_uri=$redirectUri&code_challenge_method=S256"

    override suspend fun handleAuthorizationCallback(
        code: String,
        state: String,
        clientIds: OsmOAuthClientIds,
        redirectUri: String
    ): Result<OsmUserProfile> = callbackResult
}

/**
 * Fast in-memory [VoiceNoteRepository] for pure domain and ViewModel unit tests.
 */
class InMemoryVoiceNoteRepository : VoiceNoteRepository {
    private val notesState = MutableStateFlow<Map<String, VoiceNote>>(emptyMap())

    override fun observeActiveNotes(): Flow<List<VoiceNote>> =
        notesState.map { map ->
            map.values
                .filter { it.status != NoteStatus.DISCARDED }
                .sortedByDescending { it.createdAt }
        }

    override fun observeNotesByStatuses(statuses: Set<NoteStatus>): Flow<List<VoiceNote>> =
        notesState.map { map ->
            map.values
                .filter { it.status in statuses }
                .sortedByDescending { it.createdAt }
        }

    override fun observeStagedCount(): Flow<Int> =
        notesState.map { map ->
            map.values.count { it.status == NoteStatus.STAGED_NEEDS_REVIEW }
        }

    override fun observeNoteById(noteId: String): Flow<VoiceNote?> =
        notesState.map { it[noteId] }

    override suspend fun getNoteById(noteId: String): VoiceNote? = notesState.value[noteId]

    override suspend fun getNotesByStatuses(statuses: Set<NoteStatus>): List<VoiceNote> =
        notesState.value.values
            .filter { it.status in statuses }
            .sortedBy { it.createdAt }

    override suspend fun upsertNote(note: VoiceNote) {
        notesState.value = notesState.value.toMutableMap().apply { put(note.id, note) }
    }

    override suspend fun updateRefinedLocation(
        noteId: String,
        refinedLatitude: Double,
        refinedLongitude: Double,
        updatedAt: Instant
    ) {
        val current = notesState.value[noteId] ?: return
        upsertNote(
            current.copy(
                refinedLatitude = refinedLatitude,
                refinedLongitude = refinedLongitude,
                updatedAt = updatedAt
            )
        )
    }

    override suspend fun updateReviewContent(
        noteId: String,
        editedText: String,
        targetExistingOsmNoteId: Long?,
        updatedAt: Instant
    ) {
        val current = notesState.value[noteId] ?: return
        upsertNote(
            current.copy(
                editedText = editedText,
                extractedHashtags = VoiceHashtagParser.extractHashtags(editedText),
                targetExistingOsmNoteId = targetExistingOsmNoteId,
                updatedAt = updatedAt
            )
        )
    }

    override suspend fun updateStatus(
        noteId: String,
        status: NoteStatus,
        errorMessage: String?,
        updatedAt: Instant
    ) {
        val current = notesState.value[noteId] ?: return
        upsertNote(
            current.copy(
                status = status,
                lastErrorMessage = errorMessage,
                updatedAt = updatedAt
            )
        )
    }

    override suspend fun markUploaded(
        noteId: String,
        uploadedOsmNoteId: Long,
        clearAudioPath: Boolean,
        uploadedAt: Instant
    ) {
        val current = notesState.value[noteId] ?: return
        upsertNote(
            current.copy(
                status = NoteStatus.UPLOADED,
                uploadedOsmNoteId = uploadedOsmNoteId,
                uploadedAt = uploadedAt,
                audioFilePath = if (clearAudioPath) null else current.audioFilePath,
                lastErrorMessage = null,
                updatedAt = uploadedAt
            )
        )
    }

    override suspend fun markDiscarded(noteId: String, updatedAt: Instant) {
        val current = notesState.value[noteId] ?: return
        upsertNote(
            current.copy(
                status = NoteStatus.DISCARDED,
                audioFilePath = null,
                updatedAt = updatedAt
            )
        )
    }

    override suspend fun getNotesByTranscriptionStatus(status: TranscriptionStatus): List<VoiceNote> =
        notesState.value.values
            .filter { it.transcriptionStatus == status }
            .sortedBy { it.createdAt }

    override suspend fun applyTranscriptionResult(
        noteId: String,
        rawTranscription: String,
        status: TranscriptionStatus,
        updatedAt: Instant
    ) {
        val current = notesState.value[noteId] ?: return
        if (current.status == NoteStatus.DISCARDED) return
        val editedText = current.editedText.ifBlank {
            VoiceHashtagParser.normalizeSpokenHashtags(rawTranscription)
        }
        upsertNote(
            current.copy(
                rawTranscription = rawTranscription,
                editedText = editedText,
                extractedHashtags = VoiceHashtagParser.extractHashtags(editedText),
                transcriptionStatus = status,
                updatedAt = updatedAt
            )
        )
    }
}

/**
 * Deterministic fake [SpeechTranscriber]. Answers [result] for every file, or the entry in
 * [resultsByPath] when there is one.
 */
class FakeSpeechTranscriber(
    var result: TranscriptionResult = TranscriptionResult.Success("transcribed text")
) : SpeechTranscriber {
    val resultsByPath = mutableMapOf<String, TranscriptionResult>()
    val transcribedPaths = mutableListOf<String>()

    /** Runs while a file is "being transcribed", to simulate the user acting meanwhile. */
    var whileTranscribing: suspend (String) -> Unit = {}

    override suspend fun transcribeAudioFile(audioFilePath: String): TranscriptionResult {
        transcribedPaths.add(audioFilePath)
        whileTranscribing(audioFilePath)
        return resultsByPath[audioFilePath] ?: result
    }
}

/** Deterministic fake [TranscriptionScheduler] recording which notes were queued. */
class FakeTranscriptionScheduler : TranscriptionScheduler {
    val enqueuedNoteIds = mutableListOf<String>()

    override fun enqueue(noteId: String) {
        enqueuedNoteIds.add(noteId)
    }
}

/**
 * Deterministic fake [OnDeviceTagSuggestionEngine] for testing on-device AI tag suggestions,
 * model status inspection, and `wiki.openstreetmap.org` guidance without physical NPU/AICore hardware.
 */
class FakeOnDeviceTagSuggestionEngine(
    var runtimeStatus: OnDeviceAiRuntimeStatus = OnDeviceAiRuntimeStatus(
        isSystemAiCoreAvailable = true,
        isMediaPipeModelDownloaded = false,
        downloadedModelPath = null,
        activeBackendName = "FakeGeminiNanoAiCore+OsmPresetAndWikiCatalog"
    ),
    var customResultOverride: Result<List<TagSuggestionBundle>>? = null
) : OnDeviceTagSuggestionEngine {
    var suggestTagsInvocations: Int = 0
        private set
    var downloadInvocations: Int = 0
        private set

    override suspend fun getRuntimeStatus(): OnDeviceAiRuntimeStatus = runtimeStatus

    override suspend fun downloadOptionalModel(modelIdentifier: String): Result<String> {
        downloadInvocations++
        val path = "/fake/ai_models/$modelIdentifier"
        runtimeStatus = runtimeStatus.copy(
            isMediaPipeModelDownloaded = true,
            downloadedModelPath = path,
            activeBackendName = "MediaPipe On-Device SLM ($modelIdentifier) + OSM Preset & Wiki Catalog"
        )
        return Result.success(path)
    }

    override suspend fun suggestTags(
        noteText: String,
        nearbyElements: List<NearbyOsmElement>,
        mode: OnDeviceAiModelMode
    ): Result<List<TagSuggestionBundle>> {
        suggestTagsInvocations++
        customResultOverride?.let { return it }
        return Result.success(
            OsmPresetAndWikiCatalog.generateTagSuggestionBundles(
                noteText = noteText,
                nearbyElements = nearbyElements,
                modelBackendLabel = runtimeStatus.activeBackendName
            )
        )
    }
}

/**
 * Deterministic fake [OsmElementApiClient] for testing nearby `Node`/`Way`/`Relation` queries
 * and Changeset tag uploads (creating a new point `Node` or attaching tags to an existing element).
 */
class FakeOsmElementApiClient : OsmElementApiClient {
    var nearbyElementsResult: Result<List<NearbyOsmElement>> = Result.success(emptyList())
    var customUploadResult: Result<TagChangesetUploadResult>? = null

    data class TagChangesetUploadCall(
        val target: TagUploadTarget,
        val tagsToApply: Map<String, String>,
        val changesetComment: String,
        val accessToken: String,
        val environment: OsmEnvironment
    )

    val uploadCalls = mutableListOf<TagChangesetUploadCall>()

    override suspend fun fetchNearbyElements(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        environment: OsmEnvironment
    ): Result<List<NearbyOsmElement>> = nearbyElementsResult

    override suspend fun uploadTagChangeset(
        target: TagUploadTarget,
        tagsToApply: Map<String, String>,
        changesetComment: String,
        accessToken: String,
        environment: OsmEnvironment
    ): Result<TagChangesetUploadResult> {
        uploadCalls.add(
            TagChangesetUploadCall(
                target = target,
                tagsToApply = tagsToApply,
                changesetComment = changesetComment,
                accessToken = accessToken,
                environment = environment
            )
        )
        customUploadResult?.let { return it }

        val (elemType, elemId, newVer, finalTags) = when (target) {
            is TagUploadTarget.CreateNewNode ->
                Quadruple(OsmElementType.NODE, 800_100L + uploadCalls.size, 1, tagsToApply)
            is TagUploadTarget.AttachToExistingElement -> {
                val merged = target.element.existingTags + tagsToApply
                Quadruple(
                    target.element.elementType,
                    target.element.elementId,
                    target.element.version + 1,
                    merged
                )
            }
        }
        return Result.success(
            TagChangesetUploadResult(
                changesetId = 900_000L + uploadCalls.size,
                elementType = elemType,
                elementId = elemId,
                newVersion = newVer,
                appliedTags = finalTags
            )
        )
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
