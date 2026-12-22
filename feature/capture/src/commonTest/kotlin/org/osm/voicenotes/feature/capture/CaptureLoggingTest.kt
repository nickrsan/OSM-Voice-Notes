package org.osm.voicenotes.feature.capture

import kotlinx.coroutines.test.runTest
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.testing.FakeCaptureNotificationManager
import org.osm.voicenotes.core.testing.FakeHapticFeedbackController
import org.osm.voicenotes.core.testing.FakeLocationProvider
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import org.osm.voicenotes.core.testing.FakeTranscriptionScheduler
import org.osm.voicenotes.core.testing.FakeVoiceCaptureEngine
import org.osm.voicenotes.core.testing.InMemoryVoiceNoteRepository
import org.osm.voicenotes.core.testing.RecordingDiagnosticLogStore
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class CaptureLoggingTest {

    private val logStore = RecordingDiagnosticLogStore()

    @AfterTest
    fun detachLog() {
        AppLog.reset()
    }

    private fun useCase(locationProvider: FakeLocationProvider = FakeLocationProvider()) =
        CaptureVoiceNoteUseCase(
            repository = InMemoryVoiceNoteRepository(),
            locationProvider = locationProvider,
            voiceCaptureEngine = FakeVoiceCaptureEngine(),
            notificationManager = FakeCaptureNotificationManager(),
            hapticController = FakeHapticFeedbackController(),
            settingsStorage = FakeSettingsStorage(),
            transcriptionScheduler = FakeTranscriptionScheduler()
        )

    @Test
    fun stagingANoteLogsItsLengthButNotItsText() = runTest {
        AppLog.install(logStore)

        useCase().captureAssistantPreTranscribedNote("broken bench", noteId = "note_1")

        assertContains(logStore.allText, "Note note_1 staged")
        assertContains(logStore.allText, "<12 chars>")
        assertContains(logStore.allText, "~47.606, ~-122.332")
        assertFalse("broken bench" in logStore.allText)
    }

    @Test
    fun aMissingGpsFixIsLoggedWithItsReason() = runTest {
        AppLog.install(logStore)
        val noFix = FakeLocationProvider(
            initialFixResult = Result.failure(IllegalStateException("Unable to acquire GPS fix"))
        )

        useCase(noFix).captureAssistantPreTranscribedNote("broken bench", noteId = "note_2")

        assertContains(logStore.allText, "No location for the note")
        assertContains(logStore.allText, "Unable to acquire GPS fix")
        assertContains(logStore.allText, "missing GPS: true")
    }
}
