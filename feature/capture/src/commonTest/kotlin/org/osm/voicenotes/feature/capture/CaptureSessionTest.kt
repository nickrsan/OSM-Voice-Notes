package org.osm.voicenotes.feature.capture

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.osm.voicenotes.core.model.AppSettings
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.platform.CaptureCue
import org.osm.voicenotes.core.platform.CapturePermissionStatus
import org.osm.voicenotes.core.platform.VoiceCaptureEvent
import org.osm.voicenotes.core.testing.FakeCaptureNotificationManager
import org.osm.voicenotes.core.testing.FakeCapturePermissionController
import org.osm.voicenotes.core.testing.FakeHapticFeedbackController
import org.osm.voicenotes.core.testing.FakeLocationProvider
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import org.osm.voicenotes.core.testing.FakeTranscriptionScheduler
import org.osm.voicenotes.core.testing.FakeVoiceCaptureEngine
import org.osm.voicenotes.core.testing.InMemoryVoiceNoteRepository
import org.osm.voicenotes.core.ui.formatElapsedTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Behaviour of an interactive recording session: how it starts, every way it ends,
 * and what happens to the audio.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CaptureSessionTest {

    private val repository = InMemoryVoiceNoteRepository()
    private val engine = FakeVoiceCaptureEngine()
    private val haptics = FakeHapticFeedbackController()
    private val permissions = FakeCapturePermissionController()
    private val locationProvider = FakeLocationProvider()
    private val scheduler = FakeTranscriptionScheduler()

    private fun TestScope.viewModel(settings: AppSettings = AppSettings()) = VoiceCaptureViewModel(
        captureUseCase = CaptureVoiceNoteUseCase(
            repository = repository,
            locationProvider = locationProvider,
            voiceCaptureEngine = engine,
            notificationManager = FakeCaptureNotificationManager(),
            hapticController = haptics,
            settingsStorage = FakeSettingsStorage(settings),
            transcriptionScheduler = scheduler
        ),
        permissionController = permissions,
        scope = TestScope(StandardTestDispatcher(testScheduler))
    )

    private fun VoiceCaptureViewModel.record() =
        handleCaptureLaunch(preTranscribedText = null, source = CaptureSource.IN_APP_BUTTON)

    /** Emits level readings every 100 ms from [fromMillis] to [toMillis]. */
    private suspend fun TestScope.emitLevels(level: Float, fromMillis: Long, toMillis: Long) {
        for (elapsed in fromMillis..toMillis step 100L) {
            engine.emitEvent(VoiceCaptureEvent.AudioLevel(level, elapsed))
            runCurrent()
        }
    }

    private suspend fun TestScope.completeRecording(durationMillis: Long = 5_000L) {
        engine.emitEvent(
            VoiceCaptureEvent.Completed(
                finalTranscription = "",
                audioFilePath = "/data/audio/note.m4a",
                durationMillis = durationMillis
            )
        )
        advanceUntilIdle()
    }

    @Test
    fun looksUpThePositionWhileIdle() = runTest {
        permissions.setStatus(
            CapturePermissionStatus(microphoneGranted = true, locationGranted = true, notificationsGranted = true)
        )
        val viewModel = viewModel()

        viewModel.refreshIdleLocation()
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.lockedLocation)
        assertFalse(viewModel.uiState.value.isCapturing)
    }

    @Test
    fun doesNotAskForThePositionWithoutLocationPermission() = runTest {
        permissions.setStatus(
            CapturePermissionStatus(microphoneGranted = true, locationGranted = false, notificationsGranted = true)
        )
        val viewModel = viewModel()

        viewModel.refreshIdleLocation()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.lockedLocation)
    }

    @Test
    fun showsTimeAndLevelWhileRecording() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()

        engine.emitEvent(VoiceCaptureEvent.AudioLevel(0.6f, 2_300L))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isCapturing)
        assertEquals(2_300L, state.elapsedMillis)
        assertEquals(0.6f, state.audioAmplitude)
    }

    @Test
    fun stopsOnItsOwnAfterSilenceAndStagesTheNote() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()

        emitLevels(0.2f, 100L, 500L)
        emitLevels(0.75f, 600L, 2_000L)
        emitLevels(0.2f, 2_100L, 5_900L)
        assertEquals(0, engine.stopInvocations)
        emitLevels(0.2f, 6_000L, 6_500L)

        assertEquals(1, engine.stopInvocations)
        completeRecording()
        assertNotNull(viewModel.uiState.value.stagedNote)
    }

    @Test
    fun stopsWhenNoSpeechIsHeardButStillKeepsTheAudio() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()

        emitLevels(0.2f, 100L, 10_000L)
        assertEquals(1, engine.stopInvocations)
        completeRecording(durationMillis = 10_000L)

        val note = assertNotNull(viewModel.uiState.value.stagedNote)
        assertEquals("/data/audio/note.m4a", note.audioFilePath)
        assertTrue(engine.deletedAudioFilePaths.isEmpty())
    }

    @Test
    fun withStopOnSilenceOffOnlyTheTwoMinuteLimitStops() = runTest {
        val viewModel = viewModel(AppSettings(autoStopOnSilenceEnabled = false))
        viewModel.record()
        advanceUntilIdle()

        engine.emitEvent(VoiceCaptureEvent.AudioLevel(0.2f, 60_000L))
        advanceUntilIdle()
        assertEquals(0, engine.stopInvocations)

        engine.emitEvent(VoiceCaptureEvent.AudioLevel(0.2f, 120_000L))
        advanceUntilIdle()
        assertEquals(1, engine.stopInvocations)
    }

    @Test
    fun tappingStopSavesTheNote() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()

        viewModel.finishSpeakingNow()
        assertTrue(viewModel.uiState.value.isSaving)
        assertFalse(viewModel.uiState.value.isCapturing)
        advanceUntilIdle()

        assertEquals(1, engine.stopInvocations)
        completeRecording()
        assertNotNull(viewModel.uiState.value.stagedNote)
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun theRecorderStartsOnlyAfterTheStartTone() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        runCurrent()

        assertTrue(CaptureCue.RECORDING_STARTED in haptics.recordedCues)
        assertNull(engine.activeSessionNoteId)
        advanceTimeBy(300L)
        runCurrent()
        assertNotNull(engine.activeSessionNoteId)
    }

    @Test
    fun aStopTappedDuringTheStartToneStillEndsTheRecording() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        runCurrent()

        viewModel.finishSpeakingNow()
        advanceUntilIdle()
        val stopsBeforeRecorderStarted = engine.stopInvocations
        engine.emitEvent(VoiceCaptureEvent.ListeningStarted)
        advanceUntilIdle()

        assertEquals(stopsBeforeRecorderStarted + 1, engine.stopInvocations)
    }

    @Test
    fun cancelAndDiscardCancelsTheRecorderAndStagesNothing() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()

        viewModel.dismissOverlay()
        advanceUntilIdle()
        completeRecording()

        assertEquals(1, engine.cancelInvocations)
        assertNull(viewModel.uiState.value.stagedNote)
        assertEquals(0, repository.getNotesByStatuses(setOf(org.osm.voicenotes.core.model.NoteStatus.STAGED_NEEDS_REVIEW)).size)
    }

    @Test
    fun closingWhileTheNoteIsSavingKeepsTheNote() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()

        viewModel.finishSpeakingNow()
        viewModel.dismissOverlay()
        advanceUntilIdle()
        completeRecording()

        assertEquals(0, engine.cancelInvocations)
        assertEquals(1, repository.getNotesByStatuses(setOf(org.osm.voicenotes.core.model.NoteStatus.STAGED_NEEDS_REVIEW)).size)
        // The dismissed session does not bring the overlay back to life.
        assertNull(viewModel.uiState.value.stagedNote)
    }

    @Test
    fun leavingTheScreenStopsAndSaves() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()

        viewModel.onCaptureScreenHidden()
        advanceUntilIdle()

        assertEquals(1, engine.stopInvocations)
        assertEquals(0, engine.cancelInvocations)
    }

    @Test
    fun launchingAgainWhileRecordingLeavesTheRecordingAlone() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()
        val firstNoteId = engine.activeSessionNoteId

        viewModel.record()
        advanceUntilIdle()

        assertEquals(firstNoteId, engine.activeSessionNoteId)
        assertEquals(1, permissions.requestInvocations)
        assertEquals(0, engine.stopInvocations)
    }

    @Test
    fun deniedMicrophoneStartsNoRecordingAndOffersTheSettings() = runTest {
        permissions.grantedOnRequest = CapturePermissionStatus(
            microphoneGranted = false,
            locationGranted = true,
            notificationsGranted = true
        )
        val viewModel = viewModel()

        viewModel.record()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isCapturing)
        assertEquals(permissions.grantedOnRequest, state.deniedPermissions)
        assertNull(engine.activeSessionNoteId)
        assertTrue(haptics.recordedCues.isEmpty())

        viewModel.openPermissionSettings()
        assertEquals(1, permissions.openSettingsInvocations)
    }

    @Test
    fun deniedLocationStillRecordsAndStagesANoteWithoutGps() = runTest {
        permissions.grantedOnRequest = CapturePermissionStatus(
            microphoneGranted = true,
            locationGranted = false,
            notificationsGranted = false
        )
        locationProvider.initialFixResult = Result.failure(SecurityException("Location denied"))
        val viewModel = viewModel()

        viewModel.record()
        advanceUntilIdle()
        completeRecording()

        val note = assertNotNull(viewModel.uiState.value.stagedNote)
        assertTrue(note.capturedLocation.isMissingFix)
    }

    @Test
    fun aRecordedNoteIsStagedAsPendingAndQueuedForTranscription() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()

        completeRecording()

        val note = assertNotNull(viewModel.uiState.value.stagedNote)
        assertEquals(TranscriptionStatus.PENDING, note.transcriptionStatus)
        assertEquals("", note.editedText)
        assertEquals(listOf(note.id), scheduler.enqueuedNoteIds)
    }

    @Test
    fun textFromTheEngineIsAlreadyFinalAndNotQueued() = runTest {
        val viewModel = viewModel()
        viewModel.record()
        advanceUntilIdle()

        engine.emitEvent(VoiceCaptureEvent.Completed("bench", "/data/audio/note.m4a", 3_000L))
        advanceUntilIdle()

        val note = assertNotNull(viewModel.uiState.value.stagedNote)
        assertEquals(TranscriptionStatus.COMPLETED, note.transcriptionStatus)
        assertTrue(scheduler.enqueuedNoteIds.isEmpty())
    }

    @Test
    fun formatsTheRecordingTime() {
        assertEquals("0:00", formatElapsedTime(400L))
        assertEquals("0:09", formatElapsedTime(9_999L))
        assertEquals("2:00", formatElapsedTime(120_000L))
    }
}
