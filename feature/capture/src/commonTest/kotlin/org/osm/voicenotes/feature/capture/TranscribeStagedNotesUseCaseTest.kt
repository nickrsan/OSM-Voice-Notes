package org.osm.voicenotes.feature.capture

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.platform.TranscriptionResult
import org.osm.voicenotes.core.testing.FakeSpeechTranscriber
import org.osm.voicenotes.core.testing.InMemoryVoiceNoteRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TranscribeStagedNotesUseCaseTest {

    private val repository = InMemoryVoiceNoteRepository()
    private val transcriber = FakeSpeechTranscriber()
    private val useCase = TranscribeStagedNotesUseCase(repository, transcriber)

    private suspend fun stage(
        id: String = "note_1",
        text: String = "",
        status: NoteStatus = NoteStatus.STAGED_NEEDS_REVIEW,
        audioFilePath: String? = "/data/audio/$id.m4a",
        transcriptionStatus: TranscriptionStatus = TranscriptionStatus.PENDING,
        createdAtMillis: Long = 1_000L
    ) {
        val time = Instant.fromEpochMilliseconds(createdAtMillis)
        val location = GeoLocation(latitude = 47.6, longitude = -122.3, accuracyMeters = 5f, capturedAt = time)
        repository.upsertNote(
            VoiceNote(
                id = id,
                capturedLocation = location,
                refinedLatitude = location.latitude,
                refinedLongitude = location.longitude,
                rawTranscription = "",
                editedText = text,
                audioFilePath = audioFilePath,
                audioDurationMillis = 4_000L,
                status = status,
                captureSource = CaptureSource.IN_APP_BUTTON,
                createdAt = time,
                updatedAt = time,
                transcriptionStatus = transcriptionStatus
            )
        )
    }

    private suspend fun note(id: String = "note_1") = repository.getNoteById(id)!!

    @Test
    fun successFillsTextAndHashtags() = runTest {
        stage()
        transcriber.result = TranscriptionResult.Success("broken ramp hashtag wheelchair")

        val status = useCase.transcribeNote("note_1")

        assertEquals(TranscriptionStatus.COMPLETED, status)
        assertEquals("broken ramp hashtag wheelchair", note().rawTranscription)
        assertEquals("broken ramp #wheelchair", note().editedText)
        assertEquals(listOf("#wheelchair"), note().extractedHashtags)
    }

    @Test
    fun noSpeechAndBlankResultsAreMarkedAsSuch() = runTest {
        stage(id = "note_1")
        stage(id = "note_2")
        transcriber.resultsByPath["/data/audio/note_1.m4a"] = TranscriptionResult.NoSpeech
        transcriber.resultsByPath["/data/audio/note_2.m4a"] = TranscriptionResult.Success("   ")

        assertEquals(TranscriptionStatus.NO_SPEECH, useCase.transcribeNote("note_1"))
        assertEquals(TranscriptionStatus.NO_SPEECH, useCase.transcribeNote("note_2"))
        assertEquals("", note("note_1").editedText)
    }

    @Test
    fun failureKeepsTheReasonAndTheAudio() = runTest {
        stage()
        transcriber.result = TranscriptionResult.Failed("Speech recognition failed (error 5).", isRetryable = true)

        assertEquals(TranscriptionStatus.FAILED, useCase.transcribeNote("note_1"))

        assertEquals("Speech recognition failed (error 5).", note().lastErrorMessage)
        assertEquals("/data/audio/note_1.m4a", note().audioFilePath)
    }

    @Test
    fun aCrashingTranscriberCountsAsAFailure() = runTest {
        stage()
        transcriber.whileTranscribing = { throw IllegalStateException("recognizer died") }

        assertEquals(TranscriptionStatus.FAILED, useCase.transcribeNote("note_1"))
        assertEquals("recognizer died", note().lastErrorMessage)
    }

    @Test
    fun textTypedByHandIsNeverOverwritten() = runTest {
        stage()
        transcriber.whileTranscribing = {
            repository.updateReviewContent("note_1", "typed by hand #mine", null)
        }

        useCase.transcribeNote("note_1")

        assertEquals("typed by hand #mine", note().editedText)
        assertEquals(listOf("#mine"), note().extractedHashtags)
        assertEquals("transcribed text", note().rawTranscription)
        assertEquals(TranscriptionStatus.COMPLETED, note().transcriptionStatus)
    }

    @Test
    fun discardedNotesAreSkippedEvenWhenDiscardedMidway() = runTest {
        stage(id = "note_1", status = NoteStatus.DISCARDED)
        stage(id = "note_2")
        transcriber.whileTranscribing = { repository.markDiscarded("note_2") }

        useCase.transcribeNote("note_1")
        useCase.transcribeNote("note_2")

        assertEquals(listOf("/data/audio/note_2.m4a"), transcriber.transcribedPaths)
        assertEquals("", note("note_2").editedText)
    }

    @Test
    fun aNoteWithoutAudioFailsWithoutCallingTheTranscriber() = runTest {
        stage(audioFilePath = null)

        assertEquals(TranscriptionStatus.FAILED, useCase.transcribeNote("note_1"))
        assertTrue(transcriber.transcribedPaths.isEmpty())
        assertEquals(TranscriptionStatus.FAILED, useCase.transcribeNote("missing"))
    }

    @Test
    fun aNoteUploadedWhilePendingIsClosedWithoutTranscribing() = runTest {
        stage(text = "typed", status = NoteStatus.UPLOADED, audioFilePath = null)

        assertEquals(TranscriptionStatus.COMPLETED, useCase.transcribeNote("note_1"))

        assertTrue(transcriber.transcribedPaths.isEmpty())
        assertNull(note().lastErrorMessage)
    }

    @Test
    fun alreadyFinishedNotesAreNotTranscribedAgain() = runTest {
        stage(text = "done", transcriptionStatus = TranscriptionStatus.COMPLETED)

        useCase.transcribeNote("note_1")

        assertTrue(transcriber.transcribedPaths.isEmpty())
    }

    @Test
    fun notesAreTranscribedOneAfterTheOther() = runTest {
        stage(id = "note_1", createdAtMillis = 1_000L)
        stage(id = "note_2", createdAtMillis = 2_000L)
        val firstMayFinish = CompletableDeferred<Unit>()
        transcriber.whileTranscribing = { path -> if ("note_1" in path) firstMayFinish.await() }

        val first = async { useCase.transcribeNote("note_1") }
        val second = async { useCase.transcribeNote("note_2") }
        runCurrent()
        assertEquals(listOf("/data/audio/note_1.m4a"), transcriber.transcribedPaths)

        firstMayFinish.complete(Unit)
        first.await()
        second.await()
        assertEquals(2, transcriber.transcribedPaths.size)
    }

    @Test
    fun pendingNotesAreResumedOldestFirst() = runTest {
        stage(id = "newer", createdAtMillis = 2_000L)
        stage(id = "older", createdAtMillis = 1_000L)
        stage(id = "done", transcriptionStatus = TranscriptionStatus.COMPLETED)

        assertEquals(2, useCase.transcribeAllPending())

        assertEquals(listOf("/data/audio/older.m4a", "/data/audio/newer.m4a"), transcriber.transcribedPaths)
        assertEquals(TranscriptionStatus.COMPLETED, note("newer").transcriptionStatus)
    }
}
