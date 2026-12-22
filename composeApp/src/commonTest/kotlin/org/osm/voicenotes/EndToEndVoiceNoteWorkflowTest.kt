package org.osm.voicenotes

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.CardinalDirection
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.TagUploadNoteDisposition
import org.osm.voicenotes.core.platform.TranscriptionResult
import org.osm.voicenotes.core.platform.VoiceCaptureEvent
import org.osm.voicenotes.core.testing.FakeAudioFilePlayer
import org.osm.voicenotes.core.testing.FakeBackgroundSyncScheduler
import org.osm.voicenotes.core.testing.FakeCaptureNotificationManager
import org.osm.voicenotes.core.testing.FakeCapturePermissionController
import org.osm.voicenotes.core.testing.FakeHapticFeedbackController
import org.osm.voicenotes.core.testing.FakeLocationProvider
import org.osm.voicenotes.core.testing.FakeOnDeviceTagSuggestionEngine
import org.osm.voicenotes.core.testing.FakeOsmElementApiClient
import org.osm.voicenotes.core.testing.FakeOsmNotesApiClient
import org.osm.voicenotes.core.testing.FakeSecureAuthStorage
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import org.osm.voicenotes.core.testing.FakeSpeechTranscriber
import org.osm.voicenotes.core.testing.FakeTranscriptionScheduler
import org.osm.voicenotes.core.testing.FakeVoiceCaptureEngine
import org.osm.voicenotes.core.testing.InMemoryVoiceNoteRepository
import org.osm.voicenotes.feature.capture.CaptureVoiceNoteUseCase
import org.osm.voicenotes.feature.capture.TranscribeStagedNotesUseCase
import org.osm.voicenotes.feature.capture.VoiceCaptureViewModel
import org.osm.voicenotes.feature.review.NoteReviewViewModel
import org.osm.voicenotes.feature.review.StagedNotesListViewModel
import org.osm.voicenotes.feature.review.SyncApprovedNotesUseCase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * End-to-End integration test verifying the complete user journey across modules:
 * 1. Voice capture via Quick Settings Tile / Assistant (`:feature:capture`)
 * 2. Local staging of coordinates, `.m4a` audio, and transcription (`:core:database`)
 * 3. Staged list observation, audio playback, and 5m accessible pin nudge (`:feature:review`)
 * 4. Authenticated OSM upload and automatic `.m4a` audio purge (`:core:network` + `:core:platform`)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EndToEndVoiceNoteWorkflowTest {

    @Test
    fun fullVoiceCaptureToMapRefinementToAuthenticatedOsmUploadPurgesLocalAudio() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)

        val repository = InMemoryVoiceNoteRepository()
        val locationProvider = FakeLocationProvider()
        val voiceEngine = FakeVoiceCaptureEngine()
        val audioPlayer = FakeAudioFilePlayer()
        val notificationManager = FakeCaptureNotificationManager()
        val hapticController = FakeHapticFeedbackController()
        val syncScheduler = FakeBackgroundSyncScheduler()
        val settingsStorage = FakeSettingsStorage()
        val authStorage = FakeSecureAuthStorage(
            initialProfile = OsmUserProfile(
                osmUserId = 12345L,
                displayName = "nick_osm",
                environment = OsmEnvironment.SANDBOX,
                accessToken = "e2e_sandbox_token",
                authenticatedAt = Instant.fromEpochMilliseconds(1_735_400_000_000L)
            )
        )
        val osmApiClient = FakeOsmNotesApiClient().apply {
            createNoteResult = Result.success(700_800L)
        }

        val captureUseCase = CaptureVoiceNoteUseCase(
            repository = repository,
            locationProvider = locationProvider,
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            hapticController = hapticController,
            settingsStorage = settingsStorage,
            transcriptionScheduler = FakeTranscriptionScheduler()
        )
        val syncUseCase = SyncApprovedNotesUseCase(
            repository = repository,
            osmApiClient = osmApiClient,
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            backgroundSyncScheduler = syncScheduler,
            authStorage = authStorage,
            settingsStorage = settingsStorage
        )

        val captureViewModel = VoiceCaptureViewModel(captureUseCase, FakeCapturePermissionController(), scope)
        val listViewModel = StagedNotesListViewModel(repository, settingsStorage, scope)
        val reviewViewModel = NoteReviewViewModel(
            repository = repository,
            osmApiClient = osmApiClient,
            audioFilePlayer = audioPlayer,
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            settingsStorage = settingsStorage,
            syncApprovedNotesUseCase = syncUseCase,
            scope = scope
        )

        // Step 1: Launch hands-free capture without pre-transcribed text
        captureViewModel.handleCaptureLaunch(
            preTranscribedText = null,
            source = CaptureSource.QUICK_SETTINGS_TILE
        )
        advanceUntilIdle()

        voiceEngine.emitEvent(
            VoiceCaptureEvent.Completed(
                finalTranscription = "Blocked bike lane at 4th Street hashtag cycleway",
                audioFilePath = "/data/audio/e2e-note.m4a",
                durationMillis = 3_600L
            )
        )
        advanceUntilIdle()

        val stagedNote = requireNotNull(captureViewModel.uiState.value.stagedNote)
        assertEquals(NoteStatus.STAGED_NEEDS_REVIEW, stagedNote.status)
        assertEquals(1, listViewModel.uiState.value.stagedNeedsReviewCount)

        // Step 2: Open staged note in Review screen, play audio, nudge pin East by 5m, and edit text
        reviewViewModel.loadNote(stagedNote.id)
        advanceUntilIdle()

        reviewViewModel.toggleAudioPlayback()
        advanceUntilIdle()
        assertTrue(reviewViewModel.uiState.value.audioPlaybackState.isPlaying)

        reviewViewModel.nudgePin(CardinalDirection.EAST, stepMeters = 5.0)
        reviewViewModel.onEditedTextChanged("Blocked protected bike lane at 4th Street #cycleway")
        advanceUntilIdle()

        // Step 3: Approve & Upload online
        reviewViewModel.approveAndUpload(isOnline = true)
        advanceUntilIdle()

        val finalPersisted = requireNotNull(repository.getNoteById(stagedNote.id))
        assertEquals(NoteStatus.UPLOADED, finalPersisted.status)
        assertEquals(700_800L, finalPersisted.uploadedOsmNoteId)
        assertNull(finalPersisted.audioFilePath)
        assertTrue("/data/audio/e2e-note.m4a" in voiceEngine.deletedAudioFilePaths)
        assertEquals(1, osmApiClient.createNoteCalls.size)
        assertEquals("Blocked protected bike lane at 4th Street #cycleway", osmApiClient.createNoteCalls.first().text)
    }

    @Test
    fun recordThenTranscribeThenReviewThenUploadDeletesTheAudio() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)

        val repository = InMemoryVoiceNoteRepository()
        val voiceEngine = FakeVoiceCaptureEngine()
        val notificationManager = FakeCaptureNotificationManager()
        val settingsStorage = FakeSettingsStorage()
        val osmApiClient = FakeOsmNotesApiClient()
        val transcriber = FakeSpeechTranscriber(TranscriptionResult.Success("lamp out hashtag streetlamp"))
        val scheduler = FakeTranscriptionScheduler()
        val authStorage = FakeSecureAuthStorage(
            initialProfile = OsmUserProfile(
                osmUserId = 12345L,
                displayName = "nick_osm",
                environment = OsmEnvironment.SANDBOX,
                accessToken = "e2e_sandbox_token",
                authenticatedAt = Instant.fromEpochMilliseconds(1_735_400_000_000L)
            )
        )
        val captureUseCase = CaptureVoiceNoteUseCase(
            repository = repository,
            locationProvider = FakeLocationProvider(),
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            hapticController = FakeHapticFeedbackController(),
            settingsStorage = settingsStorage,
            transcriptionScheduler = scheduler
        )
        val syncUseCase = SyncApprovedNotesUseCase(
            repository = repository,
            osmApiClient = osmApiClient,
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            backgroundSyncScheduler = FakeBackgroundSyncScheduler(),
            authStorage = authStorage,
            settingsStorage = settingsStorage
        )
        val captureViewModel = VoiceCaptureViewModel(captureUseCase, FakeCapturePermissionController(), scope)
        val reviewViewModel = NoteReviewViewModel(
            repository = repository,
            osmApiClient = osmApiClient,
            audioFilePlayer = FakeAudioFilePlayer(),
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            settingsStorage = settingsStorage,
            syncApprovedNotesUseCase = syncUseCase,
            transcriptionScheduler = scheduler,
            scope = scope
        )

        // Record: the note is staged at once, without text.
        captureViewModel.handleCaptureLaunch(preTranscribedText = null, source = CaptureSource.IN_APP_BUTTON)
        advanceUntilIdle()
        voiceEngine.emitEvent(VoiceCaptureEvent.Completed("", "/data/audio/later.m4a", 5_000L))
        advanceUntilIdle()
        val noteId = requireNotNull(captureViewModel.uiState.value.stagedNote).id
        assertEquals(listOf(noteId), scheduler.enqueuedNoteIds)

        // Transcribe while the review screen is open.
        reviewViewModel.loadNote(noteId)
        advanceUntilIdle()
        TranscribeStagedNotesUseCase(repository, transcriber).transcribeNote(noteId)
        advanceUntilIdle()
        assertEquals("lamp out #streetlamp", reviewViewModel.uiState.value.editedText)

        // Upload.
        reviewViewModel.approveAndUpload(isOnline = true)
        advanceUntilIdle()

        assertEquals("lamp out #streetlamp", osmApiClient.createNoteCalls.single().text)
        assertEquals(NoteStatus.UPLOADED, requireNotNull(repository.getNoteById(noteId)).status)
        assertTrue("/data/audio/later.m4a" in voiceEngine.deletedAudioFilePaths)
    }

    @Test
    fun optInOnDeviceAiTagSuggestionsEndToEndWorkflowWithWikiGuidanceAndPerNoteDispositions() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)

        val repository = InMemoryVoiceNoteRepository()
        val locationProvider = FakeLocationProvider()
        val voiceEngine = FakeVoiceCaptureEngine()
        val audioPlayer = FakeAudioFilePlayer()
        val notificationManager = FakeCaptureNotificationManager()
        val hapticController = FakeHapticFeedbackController()
        val syncScheduler = FakeBackgroundSyncScheduler()
        val settingsStorage = FakeSettingsStorage()
        val authStorage = FakeSecureAuthStorage(
            initialProfile = OsmUserProfile(
                osmUserId = 12345L,
                displayName = "nick_osm",
                environment = OsmEnvironment.SANDBOX,
                accessToken = "e2e_sandbox_token",
                authenticatedAt = Instant.fromEpochMilliseconds(1_735_400_000_000L)
            )
        )
        val osmApiClient = FakeOsmNotesApiClient()
        val osmElementApiClient = FakeOsmElementApiClient()
        val tagSuggestionEngine = FakeOnDeviceTagSuggestionEngine()

        // Enable opt-in AI Tag Suggestions in Settings
        settingsStorage.updateSettings { it.copy(aiTagSuggestionsEnabled = true) }

        val captureUseCase = CaptureVoiceNoteUseCase(
            repository = repository,
            locationProvider = locationProvider,
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            hapticController = hapticController,
            settingsStorage = settingsStorage,
            transcriptionScheduler = FakeTranscriptionScheduler()
        )
        val syncUseCase = SyncApprovedNotesUseCase(
            repository = repository,
            osmApiClient = osmApiClient,
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            backgroundSyncScheduler = syncScheduler,
            authStorage = authStorage,
            settingsStorage = settingsStorage
        )

        val captureViewModel = VoiceCaptureViewModel(captureUseCase, FakeCapturePermissionController(), scope)
        val reviewViewModel = NoteReviewViewModel(
            repository = repository,
            osmApiClient = osmApiClient,
            audioFilePlayer = audioPlayer,
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            settingsStorage = settingsStorage,
            syncApprovedNotesUseCase = syncUseCase,
            osmElementApiClient = osmElementApiClient,
            tagSuggestionEngine = tagSuggestionEngine,
            authStorage = authStorage,
            scope = scope
        )

        captureViewModel.handleCaptureLaunch(
            preTranscribedText = "Public drinking water fountain wheelchair accessible",
            source = CaptureSource.ASSISTANT_WITH_TEXT
        )
        advanceUntilIdle()

        val staged = requireNotNull(captureViewModel.uiState.value.stagedNote)
        reviewViewModel.loadNote(staged.id)
        advanceUntilIdle()

        assertTrue(reviewViewModel.uiState.value.aiTagSuggestionsEnabled)
        assertEquals("drinking_water", reviewViewModel.uiState.value.selectedTags["amenity"])
        assertEquals("yes", reviewViewModel.uiState.value.selectedTags["wheelchair"])
        assertTrue(
            reviewViewModel.uiState.value.tagSuggestionBundles.first().wikiUrl.contains("wiki.openstreetmap.org")
        )

        reviewViewModel.selectTagUploadDisposition(TagUploadNoteDisposition.RESOLVE_WHOLE_NOTE)
        reviewViewModel.uploadSelectedTags(isOnline = true)
        advanceUntilIdle()

        val finalNote = requireNotNull(repository.getNoteById(staged.id))
        assertEquals(NoteStatus.UPLOADED, finalNote.status)
        assertEquals(1, osmElementApiClient.uploadCalls.size)
        assertEquals(0, osmApiClient.createNoteCalls.size)
    }
}
