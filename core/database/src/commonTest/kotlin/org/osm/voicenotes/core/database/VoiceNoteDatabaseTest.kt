package org.osm.voicenotes.core.database

import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.VoiceNote
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceNoteDatabaseTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: DefaultVoiceNoteRepository

    private val baseTime = Instant.fromEpochMilliseconds(1_735_100_000_000L)

    @BeforeTest
    fun setUp() {
        database = createInMemoryTestDatabase()
        repository = DefaultVoiceNoteRepository(database.voiceNoteDao())
    }

    @AfterTest
    fun tearDown() {
        if (::database.isInitialized) {
            database.close()
        }
    }

    @Test
    fun upsertAndObserveStagedNotePersistsCoordinatesAccuracyAndAudioPath() = runTest {
        val sampleNote = buildSampleVoiceNote(
            id = "note-stage-1",
            status = NoteStatus.STAGED_NEEDS_REVIEW,
            audioFilePath = "/data/audio/note-stage-1.m4a"
        )

        repository.upsertNote(sampleNote)

        repository.observeActiveNotes().test {
            val activeNotes = awaitItem()
            assertEquals(1, activeNotes.size)
            val persisted = activeNotes.first()
            assertEquals("note-stage-1", persisted.id)
            assertEquals(47.6062, persisted.capturedLocation.latitude, 0.0001)
            assertEquals(-122.3321, persisted.capturedLocation.longitude, 0.0001)
            assertEquals(5.5f, persisted.capturedLocation.accuracyMeters)
            assertEquals("/data/audio/note-stage-1.m4a", persisted.audioFilePath)
            assertEquals(listOf("#wheelchair"), persisted.extractedHashtags)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun updateRefinedCoordinatesPreservesOriginalCapturedLocation() = runTest {
        val sampleNote = buildSampleVoiceNote(id = "note-refine-1")
        repository.upsertNote(sampleNote)

        val newLat = 47.6070
        val newLon = -122.3330
        repository.updateRefinedLocation(
            noteId = "note-refine-1",
            refinedLatitude = newLat,
            refinedLongitude = newLon,
            updatedAt = Instant.fromEpochMilliseconds(baseTime.toEpochMilliseconds() + 5_000L)
        )

        val updated = repository.getNoteById("note-refine-1")
        assertNotNull(updated)
        assertEquals(47.6062, updated.capturedLocation.latitude, 0.0001)
        assertEquals(-122.3321, updated.capturedLocation.longitude, 0.0001)
        assertEquals(newLat, updated.refinedLatitude, 0.0001)
        assertEquals(newLon, updated.refinedLongitude, 0.0001)
        assertTrue(updated.pinOffsetMeters > 80.0)
    }

    @Test
    fun markUploadedTransitionsStatusRecordsOsmIdAndClearsAudioPath() = runTest {
        val sampleNote = buildSampleVoiceNote(
            id = "note-upload-1",
            status = NoteStatus.QUEUED_FOR_UPLOAD,
            audioFilePath = "/data/audio/note-upload-1.m4a"
        )
        repository.upsertNote(sampleNote)

        val uploadInstant = Instant.fromEpochMilliseconds(baseTime.toEpochMilliseconds() + 10_000L)
        repository.markUploaded(
            noteId = "note-upload-1",
            uploadedOsmNoteId = 4_200_999L,
            clearAudioPath = true,
            uploadedAt = uploadInstant
        )

        val uploaded = repository.getNoteById("note-upload-1")
        assertNotNull(uploaded)
        assertEquals(NoteStatus.UPLOADED, uploaded.status)
        assertEquals(4_200_999L, uploaded.uploadedOsmNoteId)
        assertNull(uploaded.audioFilePath)
        assertEquals(uploadInstant, uploaded.uploadedAt)
    }

    @Test
    fun markDiscardedHidesNoteFromActiveListAndClearsAudioPath() = runTest {
        val sampleNote = buildSampleVoiceNote(
            id = "note-discard-1",
            status = NoteStatus.STAGED_NEEDS_REVIEW,
            audioFilePath = "/data/audio/note-discard-1.m4a"
        )
        repository.upsertNote(sampleNote)

        repository.markDiscarded(
            noteId = "note-discard-1",
            updatedAt = Instant.fromEpochMilliseconds(baseTime.toEpochMilliseconds() + 2_000L)
        )

        val discarded = repository.getNoteById("note-discard-1")
        assertNotNull(discarded)
        assertEquals(NoteStatus.DISCARDED, discarded.status)
        assertNull(discarded.audioFilePath)

        repository.observeActiveNotes().test {
            val activeNotes = awaitItem()
            assertTrue(activeNotes.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun buildSampleVoiceNote(
        id: String,
        status: NoteStatus = NoteStatus.STAGED_NEEDS_REVIEW,
        audioFilePath: String? = "/data/audio/$id.m4a"
    ): VoiceNote {
        val location = GeoLocation(
            latitude = 47.6062,
            longitude = -122.3321,
            accuracyMeters = 5.5f,
            bearingDegrees = 180.0f,
            speedMetersPerSecond = 1.4f,
            capturedAt = baseTime
        )
        return VoiceNote(
            id = id,
            capturedLocation = location,
            refinedLatitude = location.latitude,
            refinedLongitude = location.longitude,
            rawTranscription = "Missing tactile paving hashtag wheelchair",
            editedText = "Missing tactile paving #wheelchair",
            audioFilePath = audioFilePath,
            audioDurationMillis = 3_500L,
            status = status,
            captureSource = CaptureSource.ASSISTANT_VOICE_FALLBACK,
            createdAt = baseTime,
            updatedAt = baseTime
        )
    }
}
