package org.osm.voicenotes.feature.capture

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import org.osm.voicenotes.core.database.VoiceNoteRepository
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.LogRedaction
import org.osm.voicenotes.core.platform.SpeechTranscriber
import org.osm.voicenotes.core.platform.TranscriptionResult

/**
 * Fills in the text of staged notes from their saved audio, one note at a time, in the order in
 * which they were requested.
 */
class TranscribeStagedNotesUseCase(
    private val repository: VoiceNoteRepository,
    private val speechTranscriber: SpeechTranscriber,
    private val clock: Clock = Clock.System
) {
    /** Recognizers handle one request at a time. The mutex is fair, so the order is kept. */
    private val mutex = Mutex()

    /**
     * Transcribes one note if it is still waiting for text, and returns its resulting status.
     * A note that no longer exists is reported as `FAILED`.
     */
    suspend fun transcribeNote(noteId: String): TranscriptionStatus = mutex.withLock {
        val note = repository.getNoteById(noteId) ?: return@withLock TranscriptionStatus.FAILED
        if (note.transcriptionStatus != TranscriptionStatus.PENDING) {
            return@withLock note.transcriptionStatus
        }
        when (note.status) {
            NoteStatus.DISCARDED -> note.transcriptionStatus
            // Uploaded with hand-typed text while waiting: nothing is left to do.
            NoteStatus.UPLOADED -> store(note, note.rawTranscription, TranscriptionStatus.COMPLETED)
            else -> transcribe(note)
        }
    }

    /** Picks up everything that was still waiting, e.g. after the app was closed. */
    suspend fun transcribeAllPending(): Int {
        val pending = repository.getNotesByTranscriptionStatus(TranscriptionStatus.PENDING)
        if (pending.isNotEmpty()) AppLog.info(TAG, "Resuming ${pending.size} pending transcription(s)")
        pending.forEach { transcribeNote(it.id) }
        return pending.size
    }

    private suspend fun transcribe(note: VoiceNote): TranscriptionStatus {
        val audioFilePath = note.audioFilePath
        if (audioFilePath.isNullOrBlank()) {
            return fail(note, "The note has no audio recording.")
        }

        AppLog.info(TAG, "Transcribing note ${note.id} (${note.audioDurationMillis ?: 0L}ms of audio)")
        val result = try {
            speechTranscriber.transcribeAudioFile(audioFilePath)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            AppLog.error(TAG, "Transcriber crashed for note ${note.id}", error)
            TranscriptionResult.Failed(error.message ?: "Unexpected transcription error", isRetryable = true)
        }

        return when (result) {
            is TranscriptionResult.Success -> {
                val text = result.text.trim()
                if (text.isEmpty()) {
                    store(note, "", TranscriptionStatus.NO_SPEECH)
                } else {
                    AppLog.info(TAG, "Note ${note.id} transcribed: ${LogRedaction.noteText(text)}")
                    store(note, text, TranscriptionStatus.COMPLETED)
                }
            }

            TranscriptionResult.NoSpeech -> store(note, "", TranscriptionStatus.NO_SPEECH)

            is TranscriptionResult.Failed -> fail(note, result.reason)
        }
    }

    private suspend fun store(note: VoiceNote, text: String, status: TranscriptionStatus): TranscriptionStatus {
        repository.applyTranscriptionResult(note.id, text, status, clock.now())
        AppLog.info(TAG, "Note ${note.id} transcription status: $status")
        return status
    }

    private suspend fun fail(note: VoiceNote, reason: String): TranscriptionStatus {
        AppLog.warn(TAG, "Transcription of note ${note.id} failed: $reason")
        // Keep the reason on the note, so that the review screen can explain it. The note is read
        // again because the user may have acted on it while the recognizer was busy.
        val latest = repository.getNoteById(note.id)
        if (latest?.status == NoteStatus.STAGED_NEEDS_REVIEW) {
            repository.updateStatus(note.id, latest.status, reason, clock.now())
        }
        return store(note, note.rawTranscription, TranscriptionStatus.FAILED)
    }

    private companion object {
        const val TAG = "Transcription"
    }
}
