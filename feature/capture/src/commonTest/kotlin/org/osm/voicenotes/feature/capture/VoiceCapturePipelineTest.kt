package org.osm.voicenotes.feature.capture

import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.GpsConfidence
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.platform.CaptureCue
import org.osm.voicenotes.core.platform.VoiceCaptureEvent
import org.osm.voicenotes.core.testing.FakeCaptureNotificationManager
import org.osm.voicenotes.core.testing.FakeCapturePermissionController
import org.osm.voicenotes.core.testing.FakeHapticFeedbackController
import org.osm.voicenotes.core.testing.FakeLocationProvider
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import org.osm.voicenotes.core.testing.FakeTranscriptionScheduler
import org.osm.voicenotes.core.testing.FakeVoiceCaptureEngine
import org.osm.voicenotes.core.testing.InMemoryVoiceNoteRepository
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceCapturePipelineTest {

    private lateinit var repository: InMemoryVoiceNoteRepository
    private lateinit var locationProvider: FakeLocationProvider
    private lateinit var voiceEngine: FakeVoiceCaptureEngine
    private lateinit var notificationManager: FakeCaptureNotificationManager
    private lateinit var hapticController: FakeHapticFeedbackController
    private lateinit var settingsStorage: FakeSettingsStorage
    private lateinit var useCase: CaptureVoiceNoteUseCase

    private val baseInstant = Instant.fromEpochMilliseconds(1_735_200_000_000L)

    @BeforeTest
    fun setUp() {
        repository = InMemoryVoiceNoteRepository()
        locationProvider = FakeLocationProvider()
        voiceEngine = FakeVoiceCaptureEngine()
        notificationManager = FakeCaptureNotificationManager()
        hapticController = FakeHapticFeedbackController()
        settingsStorage = FakeSettingsStorage()

        useCase = CaptureVoiceNoteUseCase(
            repository = repository,
            locationProvider = locationProvider,
            voiceCaptureEngine = voiceEngine,
            notificationManager = notificationManager,
            hapticController = hapticController,
            settingsStorage = settingsStorage,
            transcriptionScheduler = FakeTranscriptionScheduler()
        )
    }

    @Test
    fun scenario1A_assistantPreTranscribedIntentStagesNoteImmediatelyWithGpsAndNotification() = runTest {
        val result = useCase.captureAssistantPreTranscribedNote(
            preTranscribedText = "New bike rack installed outside library hashtag bicycle",
            captureSource = CaptureSource.ASSISTANT_WITH_TEXT,
            noteId = "assistant-note-1"
        )

        assertTrue(result.isSuccess)
        val staged = result.getOrThrow()
        assertEquals("assistant-note-1", staged.id)
        assertEquals(NoteStatus.STAGED_NEEDS_REVIEW, staged.status)
        assertEquals(CaptureSource.ASSISTANT_WITH_TEXT, staged.captureSource)
        assertNull(staged.audioFilePath)
        assertEquals(
            "New bike rack installed outside library #bicycle",
            staged.editedText
        )
        assertEquals(listOf("#bicycle"), staged.extractedHashtags)
        assertEquals(1, notificationManager.postedNotifications.size)
        assertTrue(CaptureCue.LOCATION_LOCKED in hapticController.recordedCues)
        assertTrue(CaptureCue.NOTE_STAGED in hapticController.recordedCues)
    }

    @Test
    fun scenario1B_inAppAudioAndLiveSttFallbackStagesAudioPathTranscriptAndCoordinates() = runTest {
        useCase.startInteractiveVoiceCapture(
            captureSource = CaptureSource.QUICK_SETTINGS_TILE,
            noteId = "tile-note-1"
        ).test {
            // Initial listening event
            val initial = awaitItem()
            assertTrue(initial is CaptureSessionProgress.AcquiringLocationAndListening)

            voiceEngine.emitEvent(
                VoiceCaptureEvent.PartialTranscription(
                    text = "Streetlight out on 5th Ave",
                    audioAmplitude = 0.75f
                )
            )

            // Consume any location lock + partial transcript items
            var latestItem = awaitItem()
            while (latestItem !is CaptureSessionProgress.LiveTranscriptionUpdate) {
                latestItem = awaitItem()
            }
            assertEquals("Streetlight out on 5th Ave", latestItem.partialText)

            voiceEngine.emitEvent(
                VoiceCaptureEvent.Completed(
                    finalTranscription = "Streetlight out on 5th Ave hashtag streetlamp",
                    audioFilePath = "/data/audio/tile-note-1.m4a",
                    durationMillis = 4_100L
                )
            )

            val completed = awaitItem()
            assertTrue(completed is CaptureSessionProgress.NoteStaged)
            val staged = completed.stagedNote
            assertEquals(NoteStatus.STAGED_NEEDS_REVIEW, staged.status)
            assertEquals("/data/audio/tile-note-1.m4a", staged.audioFilePath)
            assertEquals(4_100L, staged.audioDurationMillis)
            assertEquals("Streetlight out on 5th Ave #streetlamp", staged.editedText)
            assertEquals(listOf("#streetlamp"), staged.extractedHashtags)
            awaitComplete()
        }
    }

    @Test
    fun scenario1C_movingUserGpsRefinementRetainsHighestAccuracyFixDuringSpeechWindow() = runTest {
        val coarseFix = GeoLocation(
            latitude = 47.6000,
            longitude = -122.3300,
            accuracyMeters = 45.0f,
            capturedAt = baseInstant
        )
        val fineFix = GeoLocation(
            latitude = 47.6062,
            longitude = -122.3321,
            accuracyMeters = 6.0f,
            bearingDegrees = 180.0f,
            speedMetersPerSecond = 4.2f,
            capturedAt = Instant.fromEpochMilliseconds(baseInstant.toEpochMilliseconds() + 1_500L)
        )
        locationProvider.initialFixResult = Result.success(coarseFix)

        useCase.startInteractiveVoiceCapture(
            captureSource = CaptureSource.HOME_WIDGET,
            noteId = "moving-note-1"
        ).test {
            awaitItem() // Initial listening

            // Emit improved 6m GPS fix during recording window
            locationProvider.emitCaptureWindowLocation(fineFix)

            voiceEngine.emitEvent(
                VoiceCaptureEvent.Completed(
                    finalTranscription = "Crosswalk repainting needed on my right",
                    audioFilePath = "/data/audio/moving-note-1.m4a",
                    durationMillis = 3_200L
                )
            )

            var item = awaitItem()
            while (item !is CaptureSessionProgress.NoteStaged) {
                item = awaitItem()
            }
            val staged = item.stagedNote
            assertEquals(6.0f, staged.capturedLocation.accuracyMeters)
            assertEquals(GpsConfidence.HIGH, staged.capturedLocation.confidence)
            assertEquals(47.6062, staged.capturedLocation.latitude, 0.0001)
            assertEquals(180.0f, staged.capturedLocation.bearingDegrees)
            awaitComplete()
        }
    }

    @Test
    fun edgeCase_noisyEnvironmentEmptyTranscriptWithValidAudioStillStagesNote() = runTest {
        useCase.startInteractiveVoiceCapture(
            captureSource = CaptureSource.ASSISTANT_VOICE_FALLBACK,
            noteId = "windy-note-1"
        ).test {
            awaitItem()

            // Simulate SpeechRecognizer failing with ERROR_NO_MATCH in heavy wind after 2.8s of audio
            voiceEngine.emitEvent(
                VoiceCaptureEvent.Error(
                    reason = "ERROR_NO_MATCH",
                    partialText = null,
                    audioFilePath = "/data/audio/windy-note-1.m4a",
                    durationMillis = 2_800L
                )
            )

            var item = awaitItem()
            while (item !is CaptureSessionProgress.NoteStaged) {
                item = awaitItem()
            }
            val staged = item.stagedNote
            assertEquals("", staged.rawTranscription)
            assertEquals("", staged.editedText)
            assertEquals(TranscriptionStatus.PENDING, staged.transcriptionStatus)
            assertFalse(staged.hasUploadableText)
            assertEquals("/data/audio/windy-note-1.m4a", staged.audioFilePath)
            assertTrue(staged.hasPlayableAudio)
            awaitComplete()
        }
    }

    @Test
    fun edgeCase_gpsTimeoutStagesNoteWithMissingLocationPlaceholderForManualPinPlacement() = runTest {
        locationProvider.initialFixResult = Result.failure(IllegalStateException("GPS timeout"))

        val result = useCase.captureAssistantPreTranscribedNote(
            preTranscribedText = "Hydrant behind bakery",
            noteId = "no-gps-note-1"
        )

        assertTrue(result.isSuccess)
        val staged = result.getOrThrow()
        assertTrue(staged.capturedLocation.isMissingFix)
        assertEquals(GpsConfidence.MISSING, staged.capturedLocation.confidence)
        assertTrue(staged.requiresManualPinPlacement)
    }

    @Test
    fun viewModel_handlesAssistantAndInteractiveLaunches() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val viewModel = VoiceCaptureViewModel(
            captureUseCase = useCase,
            permissionController = FakeCapturePermissionController(),
            scope = TestScope(dispatcher)
        )

        viewModel.handleCaptureLaunch(
            preTranscribedText = "Bench missing slats in park",
            source = CaptureSource.ASSISTANT_WITH_TEXT
        )
        advanceUntilIdle()

        val stateAfterAssistant = viewModel.uiState.value
        assertNotNull(stateAfterAssistant.stagedNote)
        assertEquals("Bench missing slats in park", stateAfterAssistant.stagedNote?.editedText)
    }
}
