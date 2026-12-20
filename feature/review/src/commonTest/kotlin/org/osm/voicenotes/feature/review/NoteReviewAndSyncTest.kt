package org.osm.voicenotes.feature.review

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.CardinalDirection
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.network.OsmApiException
import org.osm.voicenotes.core.testing.FakeAudioFilePlayer
import org.osm.voicenotes.core.testing.FakeBackgroundSyncScheduler
import org.osm.voicenotes.core.testing.FakeCaptureNotificationManager
import org.osm.voicenotes.core.testing.FakeOsmNotesApiClient
import org.osm.voicenotes.core.testing.FakeSecureAuthStorage
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import org.osm.voicenotes.core.testing.FakeVoiceCaptureEngine
import org.osm.voicenotes.core.testing.InMemoryVoiceNoteRepository
import kotlin.math.abs
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NoteReviewAndSyncTest {

    private lateinit var repository: InMemoryVoiceNoteRepository
    private lateinit var osmApiClient: FakeOsmNotesApiClient
    private lateinit var audioPlayer: FakeAudioFilePlayer
    private lateinit var voiceEngine: FakeVoiceCaptureEngine
    private lateinit var notificationManager: FakeCaptureNotificationManager
    private lateinit var syncScheduler: FakeBackgroundSyncScheduler
    private lateinit var authStorage: FakeSecureAuthStorage
    private lateinit var settingsStorage: FakeSettingsStorage
    private lateinit var syncUseCase: SyncApprovedNotesUseCase

    private val sampleInstant = Instant.fromEpochMilliseconds(1_735_300_000_000L)

    @BeforeTest
    fun setUp() {
        repository = InMemoryVoiceNoteRepository()
        osmApiClient = FakeOsmNotesApiClient()
        audioPlayer = FakeAudioFilePlayer()
        voiceEngine = FakeVoiceCaptureEngine()
        notificationManager = FakeCaptureNotificationManager()
        syncScheduler = FakeBackgroundSyncScheduler()
        authStorage = FakeSecureAuthStorage(
            initialProfile = OsmUserProfile(
                osmUserId = 77L,
                displayName = "mapper_alex",
                environment = OsmEnvironment.SANDBOX,
                accessToken = "valid_sandbox_token",
                authenticatedAt = sampleInstant
            )
        )
        settingsStorage = FakeSettingsStorage()

        syncUseCase = SyncApprovedNotesUseCase(
            repository = repository,
            osmApiClient = osmApiClient,
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            backgroundSyncScheduler = syncScheduler,
            authStorage = authStorage,
            settingsStorage = settingsStorage
        )
    }

    @Test
    fun scenario2A_draggableMapPinRefinementUpdatesRefinedCoordinatesAndResetsToOriginalGps() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val note = createSampleNote(id = "review-2a")
        repository.upsertNote(note)

        val viewModel = createViewModel(TestScope(dispatcher))
        viewModel.loadNote("review-2a")
        advanceUntilIdle()

        viewModel.onPinDragged(newLatitude = 47.6075, newLongitude = -122.3340)
        advanceUntilIdle()

        val afterDrag = viewModel.uiState.value
        assertEquals(47.6075, afterDrag.refinedLatitude, 0.0001)
        assertEquals(-122.3340, afterDrag.refinedLongitude, 0.0001)
        assertEquals(47.6062, afterDrag.note?.capturedLocation?.latitude ?: 0.0, 0.0001)
        assertTrue(afterDrag.pinOffsetMeters > 150.0)

        // Reset to original GPS
        viewModel.resetPinToOriginalGps()
        advanceUntilIdle()
        val afterReset = viewModel.uiState.value
        assertEquals(47.6062, afterReset.refinedLatitude, 0.0001)
        assertEquals(-122.3321, afterReset.refinedLongitude, 0.0001)
        assertTrue(afterReset.pinOffsetMeters < 0.1)
    }

    @Test
    fun scenario2B_nearbyOpenOsmNotesWarningAndCommentModeSubmission() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val note = createSampleNote(id = "review-2b")
        repository.upsertNote(note)

        osmApiClient.nearbyNotesResult = Result.success(
            listOf(
                NearbyOsmNote(
                    osmNoteId = 888111L,
                    latitude = 47.6063,
                    longitude = -122.3322,
                    distanceMeters = 14.0,
                    status = "open",
                    initialCommentText = "Missing curb ramp at corner",
                    createdAtIso = "2026-12-20T10:00:00Z"
                )
            )
        )

        val viewModel = createViewModel(TestScope(dispatcher))
        viewModel.loadNote("review-2b")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.hasNearbyDuplicateWarning)
        assertEquals(1, viewModel.uiState.value.nearbyOpenNotes.size)

        // User chooses to comment on existing Note #888111 instead of creating a duplicate
        viewModel.selectTargetExistingOsmNote(888111L)
        viewModel.approveAndUpload(isOnline = true)
        advanceUntilIdle()

        assertEquals(1, osmApiClient.commentNoteCalls.size)
        assertEquals(888111L, osmApiClient.commentNoteCalls.first().osmNoteId)
        assertEquals(0, osmApiClient.createNoteCalls.size)
        assertTrue( "/data/audio/review-2b.m4a" in voiceEngine.deletedAudioFilePaths )
    }

    @Test
    fun scenario2C_accessiblePinNudgeControlsShiftByFiveMetersPerPress() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val note = createSampleNote(id = "review-2c")
        repository.upsertNote(note)

        val viewModel = createViewModel(TestScope(dispatcher))
        viewModel.loadNote("review-2c")
        advanceUntilIdle()

        viewModel.nudgePin(CardinalDirection.NORTH, stepMeters = 5.0)
        advanceUntilIdle()
        assertTrue(abs(viewModel.uiState.value.pinOffsetMeters - 5.0) < 0.2)

        viewModel.nudgePin(CardinalDirection.NORTH, stepMeters = 5.0)
        advanceUntilIdle()
        assertTrue(abs(viewModel.uiState.value.pinOffsetMeters - 10.0) < 0.3)
    }

    @Test
    fun scenario3A_onlineApprovalUploadsNoteAndDeletesLocalAudioFile() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val note = createSampleNote(id = "review-3a", audioPath = "/data/audio/review-3a.m4a")
        repository.upsertNote(note)
        osmApiClient.createNoteResult = Result.success(999_001L)

        val viewModel = createViewModel(TestScope(dispatcher))
        viewModel.loadNote("review-3a")
        advanceUntilIdle()

        viewModel.approveAndUpload(isOnline = true)
        advanceUntilIdle()

        val persisted = repository.getNoteById("review-3a")
        assertEquals(NoteStatus.UPLOADED, persisted?.status)
        assertEquals(999_001L, persisted?.uploadedOsmNoteId)
        assertNull(persisted?.audioFilePath)
        assertTrue("/data/audio/review-3a.m4a" in voiceEngine.deletedAudioFilePaths)
    }

    @Test
    fun scenario3B_offlineApprovalQueuesNotePreservesAudioFileAndEnqueuesSyncWorker() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val note = createSampleNote(id = "review-3b", audioPath = "/data/audio/review-3b.m4a")
        repository.upsertNote(note)

        val viewModel = createViewModel(TestScope(dispatcher))
        viewModel.loadNote("review-3b")
        advanceUntilIdle()

        viewModel.approveAndUpload(isOnline = false)
        advanceUntilIdle()

        val persisted = repository.getNoteById("review-3b")
        assertEquals(NoteStatus.QUEUED_FOR_UPLOAD, persisted?.status)
        assertEquals("/data/audio/review-3b.m4a", persisted?.audioFilePath)
        assertTrue(voiceEngine.deletedAudioFilePaths.isEmpty())
        assertEquals(1, syncScheduler.enqueueCount)

        // When connectivity returns, background sync uploads the queued note and purges audio
        val outcomes = syncUseCase.syncAllQueuedNotes(isOnline = true)
        assertEquals(1, outcomes.size)
        assertTrue(outcomes.first() is SyncOutcome.Uploaded)
        val afterOnlineSync = repository.getNoteById("review-3b")
        assertEquals(NoteStatus.UPLOADED, afterOnlineSync?.status)
        assertNull(afterOnlineSync?.audioFilePath)
        assertTrue("/data/audio/review-3b.m4a" in voiceEngine.deletedAudioFilePaths)
    }

    @Test
    fun edgeCase_http401AndHttp429PreserveStagedAudioAndTextWithoutDataLoss() = runTest {
        val note = createSampleNote(
            id = "review-401",
            status = NoteStatus.QUEUED_FOR_UPLOAD,
            audioPath = "/data/audio/review-401.m4a"
        )
        repository.upsertNote(note)

        osmApiClient.createNoteResult = Result.failure(
            OsmApiException(httpStatusCode = 401, message = "Unauthorized")
        )
        val outcome401 = syncUseCase.syncSingleNote("review-401", isOnline = true)
        assertTrue(outcome401 is SyncOutcome.RequiresAuthentication)
        val after401 = repository.getNoteById("review-401")
        assertEquals(NoteStatus.QUEUED_FOR_UPLOAD, after401?.status)
        assertEquals("/data/audio/review-401.m4a", after401?.audioFilePath)
        assertTrue(voiceEngine.deletedAudioFilePaths.isEmpty())

        osmApiClient.createNoteResult = Result.failure(
            OsmApiException(httpStatusCode = 429, message = "Rate limit exceeded")
        )
        val outcome429 = syncUseCase.syncSingleNote("review-401", isOnline = true)
        assertTrue(outcome429 is SyncOutcome.RetriableFailure)
        assertEquals("/data/audio/review-401.m4a", repository.getNoteById("review-401")?.audioFilePath)
    }

    @Test
    fun discardNoteDeletesLocalAudioFileAndMarksDiscarded() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val note = createSampleNote(id = "review-discard", audioPath = "/data/audio/review-discard.m4a")
        repository.upsertNote(note)

        val viewModel = createViewModel(TestScope(dispatcher))
        viewModel.loadNote("review-discard")
        advanceUntilIdle()

        viewModel.discardNote()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isDiscarded)
        assertEquals(NoteStatus.DISCARDED, repository.getNoteById("review-discard")?.status)
        assertTrue("/data/audio/review-discard.m4a" in voiceEngine.deletedAudioFilePaths)
    }

    @Test
    fun accessibilityAnnouncementIncludesAccuracyTranscriptAudioAndNearbyNotesCount() {
        val note = createSampleNote(id = "a11y-1")
        val announcement = buildStagedNoteAccessibilityAnnouncement(note, nearbyOpenNotesCount = 1)
        assertTrue(announcement.contains("accuracy 6 meters"))
        assertTrue(announcement.contains("Missing crosswalk on Main Street"))
        assertTrue(announcement.contains("audio recording available"))
        assertTrue(announcement.contains("1 nearby open OSM note"))
    }

    private fun createViewModel(scope: TestScope) = NoteReviewViewModel(
        repository = repository,
        osmApiClient = osmApiClient,
        audioFilePlayer = audioPlayer,
        voiceCaptureEngine = voiceEngine,
        notificationManager = notificationManager,
        settingsStorage = settingsStorage,
        syncApprovedNotesUseCase = syncUseCase,
        scope = scope
    )

    private fun createSampleNote(
        id: String,
        status: NoteStatus = NoteStatus.STAGED_NEEDS_REVIEW,
        audioPath: String? = "/data/audio/$id.m4a"
    ): VoiceNote {
        val loc = GeoLocation(
            latitude = 47.6062,
            longitude = -122.3321,
            accuracyMeters = 6.0f,
            bearingDegrees = 90.0f,
            speedMetersPerSecond = 2.0f,
            capturedAt = sampleInstant
        )
        return VoiceNote(
            id = id,
            capturedLocation = loc,
            refinedLatitude = loc.latitude,
            refinedLongitude = loc.longitude,
            rawTranscription = "Missing crosswalk on Main Street",
            editedText = "Missing crosswalk on Main Street",
            audioFilePath = audioPath,
            audioDurationMillis = 4_000L,
            status = status,
            captureSource = CaptureSource.QUICK_SETTINGS_TILE,
            createdAt = sampleInstant,
            updatedAt = sampleInstant
        )
    }
}
