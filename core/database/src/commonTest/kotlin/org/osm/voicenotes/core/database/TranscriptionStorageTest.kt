package org.osm.voicenotes.core.database

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceNote
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TranscriptionStorageTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: DefaultVoiceNoteRepository

    private val time = Instant.fromEpochMilliseconds(1_735_100_000_000L)

    @BeforeTest
    fun setUp() {
        database = createInMemoryTestDatabase()
        repository = DefaultVoiceNoteRepository(database.voiceNoteDao())
    }

    @AfterTest
    fun tearDown() {
        database.close()
    }

    private suspend fun stage(
        id: String,
        text: String = "",
        status: NoteStatus = NoteStatus.STAGED_NEEDS_REVIEW,
        transcriptionStatus: TranscriptionStatus = TranscriptionStatus.PENDING
    ) {
        val location = GeoLocation(latitude = 47.6, longitude = -122.3, accuracyMeters = 5f, capturedAt = time)
        repository.upsertNote(
            VoiceNote(
                id = id,
                capturedLocation = location,
                refinedLatitude = location.latitude,
                refinedLongitude = location.longitude,
                rawTranscription = "",
                editedText = text,
                audioFilePath = "/data/audio/$id.m4a",
                audioDurationMillis = 2_000L,
                status = status,
                captureSource = CaptureSource.IN_APP_BUTTON,
                createdAt = time,
                updatedAt = time,
                transcriptionStatus = transcriptionStatus
            )
        )
    }

    @Test
    fun transcriptionStatusIsStoredAndQueryable() = runTest {
        stage("pending")
        stage("done", text = "text", transcriptionStatus = TranscriptionStatus.COMPLETED)

        val pending = repository.getNotesByTranscriptionStatus(TranscriptionStatus.PENDING)

        assertEquals(listOf("pending"), pending.map { it.id })
    }

    @Test
    fun aResultFillsBlankTextAndItsHashtags() = runTest {
        stage("blank", text = " \n")

        repository.applyTranscriptionResult("blank", "steps here hashtag wheelchair", TranscriptionStatus.COMPLETED, time)

        val note = repository.getNoteById("blank")!!
        assertEquals("steps here hashtag wheelchair", note.rawTranscription)
        assertEquals("steps here #wheelchair", note.editedText)
        assertEquals(listOf("#wheelchair"), note.extractedHashtags)
        assertEquals(TranscriptionStatus.COMPLETED, note.transcriptionStatus)
    }

    @Test
    fun aResultNeverReplacesExistingText() = runTest {
        stage("typed", text = "my words #mine")

        repository.applyTranscriptionResult("typed", "heard #theirs", TranscriptionStatus.COMPLETED, time)

        val note = repository.getNoteById("typed")!!
        assertEquals("my words #mine", note.editedText)
        assertEquals(listOf("#mine"), note.extractedHashtags)
        assertEquals("heard #theirs", note.rawTranscription)
    }

    @Test
    fun aResultForADiscardedNoteIsIgnored() = runTest {
        stage("gone", status = NoteStatus.DISCARDED)

        repository.applyTranscriptionResult("gone", "late text", TranscriptionStatus.COMPLETED, time)

        val note = repository.getNoteById("gone")!!
        assertEquals("", note.editedText)
        assertEquals("", note.rawTranscription)
    }
}
