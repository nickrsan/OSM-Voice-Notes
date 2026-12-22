package org.osm.voicenotes.feature.review

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.testing.FakeAudioFilePlayer
import org.osm.voicenotes.core.testing.FakeBackgroundSyncScheduler
import org.osm.voicenotes.core.testing.FakeCaptureNotificationManager
import org.osm.voicenotes.core.testing.FakeOsmNotesApiClient
import org.osm.voicenotes.core.testing.FakeSecureAuthStorage
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import org.osm.voicenotes.core.testing.FakeTranscriptionScheduler
import org.osm.voicenotes.core.testing.FakeVoiceCaptureEngine
import org.osm.voicenotes.core.testing.InMemoryVoiceNoteRepository
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Upload guard and review-screen behaviour for notes whose text is transcribed later. */
@OptIn(ExperimentalCoroutinesApi::class)
class TranscriptionReviewTest {

    private val time = Instant.fromEpochMilliseconds(1_735_100_000_000L)
    private val repository = InMemoryVoiceNoteRepository()
    private val api = FakeOsmNotesApiClient()
    private val engine = FakeVoiceCaptureEngine()
    private val scheduler = FakeTranscriptionScheduler()

    private val syncUseCase = SyncApprovedNotesUseCase(
        repository = repository,
        osmApiClient = api,
        voiceCaptureEngine = engine,
        notificationManager = FakeCaptureNotificationManager(),
        backgroundSyncScheduler = FakeBackgroundSyncScheduler(),
        authStorage = FakeSecureAuthStorage(
            OsmUserProfile(
                osmUserId = 1L,
                displayName = "mapper",
                environment = OsmEnvironment.SANDBOX,
                accessToken = "token",
                authenticatedAt = time
            )
        ),
        settingsStorage = FakeSettingsStorage()
    )

    private fun TestScope.reviewViewModel() = NoteReviewViewModel(
        repository = repository,
        osmApiClient = api,
        audioFilePlayer = FakeAudioFilePlayer(),
        voiceCaptureEngine = engine,
        notificationManager = FakeCaptureNotificationManager(),
        settingsStorage = FakeSettingsStorage(),
        syncApprovedNotesUseCase = syncUseCase,
        transcriptionScheduler = scheduler,
        scope = TestScope(StandardTestDispatcher(testScheduler))
    )

    private suspend fun stage(
        text: String = "",
        transcriptionStatus: TranscriptionStatus = TranscriptionStatus.PENDING,
        status: NoteStatus = NoteStatus.STAGED_NEEDS_REVIEW
    ) {
        val location = GeoLocation(latitude = 47.6, longitude = -122.3, accuracyMeters = 5f, capturedAt = time)
        repository.upsertNote(
            VoiceNote(
                id = "note_1",
                capturedLocation = location,
                refinedLatitude = location.latitude,
                refinedLongitude = location.longitude,
                rawTranscription = "",
                editedText = text,
                audioFilePath = "/data/audio/note_1.m4a",
                audioDurationMillis = 3_000L,
                status = status,
                captureSource = CaptureSource.IN_APP_BUTTON,
                createdAt = time,
                updatedAt = time,
                transcriptionStatus = transcriptionStatus
            )
        )
    }

    @Test
    fun aNoteWithoutTextIsNeverSentToOpenStreetMap() = runTest {
        for (text in listOf("", "   ", VoiceNote.FALLBACK_AUDIO_ONLY_TEXT)) {
            stage(text = text, status = NoteStatus.QUEUED_FOR_UPLOAD)

            val outcome = syncUseCase.syncSingleNote("note_1")

            assertIs<SyncOutcome.PermanentFailure>(outcome)
        }
        assertTrue(api.createNoteCalls.isEmpty())
        assertTrue(engine.deletedAudioFilePaths.isEmpty())
    }

    @Test
    fun uploadingIsRefusedOnTheReviewScreenUntilThereIsText() = runTest {
        stage()
        val viewModel = reviewViewModel()
        viewModel.loadNote("note_1")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.hasUploadableText)
        viewModel.approveAndUpload()
        advanceUntilIdle()

        assertContains(viewModel.uiState.value.statusMessage.orEmpty(), "Add text")
        assertEquals(NoteStatus.STAGED_NEEDS_REVIEW, repository.getNoteById("note_1")!!.status)
    }

    @Test
    fun aTranscriptArrivingWhileTheNoteIsOpenIsShownWithoutUndoingThePin() = runTest {
        stage()
        val viewModel = reviewViewModel()
        viewModel.loadNote("note_1")
        advanceUntilIdle()
        viewModel.onPinDragged(47.61, -122.31)
        advanceUntilIdle()

        repository.applyTranscriptionResult("note_1", "bench #amenity", TranscriptionStatus.COMPLETED, time)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("bench #amenity", state.editedText)
        assertEquals(listOf("#amenity"), state.extractedHashtags)
        assertEquals(TranscriptionStatus.COMPLETED, state.note?.transcriptionStatus)
        assertEquals(47.61, state.refinedLatitude)

        // Approving afterwards uploads the transcript and leaves the note finished.
        viewModel.approveAndUpload()
        advanceUntilIdle()
        assertEquals("bench #amenity", api.createNoteCalls.single().text)
        assertEquals(TranscriptionStatus.COMPLETED, repository.getNoteById("note_1")!!.transcriptionStatus)
    }

    @Test
    fun aFailedTranscriptionCanBeRetried() = runTest {
        stage(transcriptionStatus = TranscriptionStatus.FAILED)
        repository.updateStatus("note_1", NoteStatus.STAGED_NEEDS_REVIEW, "error 5")
        val viewModel = reviewViewModel()
        viewModel.loadNote("note_1")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.canTranscribeAgain)

        viewModel.transcribeAgain()
        advanceUntilIdle()

        assertEquals(listOf("note_1"), scheduler.enqueuedNoteIds)
        val note = repository.getNoteById("note_1")!!
        assertEquals(TranscriptionStatus.PENDING, note.transcriptionStatus)
        assertEquals(null, note.lastErrorMessage)
        assertFalse(viewModel.uiState.value.canTranscribeAgain)
    }

    @Test
    fun retryingIsNotOfferedOnceThereIsText() = runTest {
        stage(text = "typed", transcriptionStatus = TranscriptionStatus.FAILED)
        val viewModel = reviewViewModel()
        viewModel.loadNote("note_1")
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.canTranscribeAgain)
        viewModel.transcribeAgain()
        advanceUntilIdle()

        assertTrue(scheduler.enqueuedNoteIds.isEmpty())
    }

    @Test
    fun cardsExplainWhyThereIsNoText() = runTest {
        stage()
        val pending = repository.getNoteById("note_1")!!

        assertEquals("Transcribing…", pending.displayText)
        assertEquals(
            "Audio only – no speech recognised",
            pending.copy(transcriptionStatus = TranscriptionStatus.NO_SPEECH).displayText
        )
        assertEquals("Couldn't transcribe", pending.copy(transcriptionStatus = TranscriptionStatus.FAILED).displayText)
        assertContains(buildStagedNoteAccessibilityAnnouncement(pending), "Transcribing…")
    }
}
