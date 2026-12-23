package org.osm.voicenotes.feature.review

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.testing.FakeBackgroundSyncScheduler
import org.osm.voicenotes.core.testing.FakeCaptureNotificationManager
import org.osm.voicenotes.core.testing.FakeOsmNotesApiClient
import org.osm.voicenotes.core.testing.FakeSecureAuthStorage
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import org.osm.voicenotes.core.testing.FakeVoiceCaptureEngine
import org.osm.voicenotes.core.testing.InMemoryVoiceNoteRepository
import org.osm.voicenotes.core.testing.RecordingDiagnosticLogStore
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class UploadLoggingTest {

    private val timestamp = Instant.parse("2026-12-22T22:20:00Z")
    private val logStore = RecordingDiagnosticLogStore()

    @AfterTest
    fun detachLog() {
        AppLog.reset()
    }

    private suspend fun uploadOneNote() {
        val repository = InMemoryVoiceNoteRepository()
        val location = GeoLocation(
            latitude = 47.6062123,
            longitude = -122.3321456,
            accuracyMeters = 8f,
            capturedAt = timestamp
        )
        repository.upsertNote(
            VoiceNote(
                id = "note_1",
                capturedLocation = location,
                refinedLatitude = location.latitude,
                refinedLongitude = location.longitude,
                rawTranscription = "broken bench",
                editedText = "broken bench",
                audioFilePath = "/fake/note_1.m4a",
                audioDurationMillis = 4_000L,
                status = NoteStatus.QUEUED_FOR_UPLOAD,
                captureSource = CaptureSource.IN_APP_BUTTON,
                createdAt = timestamp,
                updatedAt = timestamp
            )
        )
        val authStorage = FakeSecureAuthStorage(
            OsmUserProfile(
                osmUserId = 1L,
                displayName = "mapper",
                environment = OsmEnvironment.SANDBOX,
                accessToken = "sandbox_token_1234567890",
                authenticatedAt = timestamp
            )
        )

        SyncApprovedNotesUseCase(
            repository = repository,
            osmApiClient = FakeOsmNotesApiClient(),
            voiceCaptureEngine = FakeVoiceCaptureEngine(),
            notificationManager = FakeCaptureNotificationManager(),
            backgroundSyncScheduler = FakeBackgroundSyncScheduler(),
            authStorage = authStorage,
            settingsStorage = FakeSettingsStorage()
        ).syncSingleNote("note_1")
    }

    @Test
    fun uploadLogRedactsTextAndPositionByDefault() = runTest {
        AppLog.install(logStore)

        uploadOneNote()

        assertContains(logStore.allText, "Uploading note note_1 to SANDBOX")
        assertContains(logStore.allText, "<12 chars>")
        assertContains(logStore.allText, "audio deleted: true")
        assertFalse("broken bench" in logStore.allText)
        assertFalse("47.6062123" in logStore.allText)
        assertFalse("sandbox_token_1234567890" in logStore.allText)
    }

    @Test
    fun uploadLogKeepsTextAndPositionButNeverTheTokenInFullDetail() = runTest {
        AppLog.install(logStore, isFullDetailEnabled = { true })

        uploadOneNote()

        assertContains(logStore.allText, "broken bench")
        assertContains(logStore.allText, "47.6062123")
        assertFalse("sandbox_token_1234567890" in logStore.allText)
    }
}
