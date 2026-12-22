package org.osm.voicenotes.core.database

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceHashtagParser
import org.osm.voicenotes.core.model.VoiceNote

/**
 * Repository abstraction over [VoiceNoteDao] providing domain-level operations
 * for staging, refining, queueing, uploading, and discarding OSM voice notes.
 */
interface VoiceNoteRepository {
    fun observeActiveNotes(): Flow<List<VoiceNote>>
    fun observeNotesByStatuses(statuses: Set<NoteStatus>): Flow<List<VoiceNote>>
    fun observeStagedCount(): Flow<Int>
    fun observeNoteById(noteId: String): Flow<VoiceNote?>
    suspend fun getNoteById(noteId: String): VoiceNote?
    suspend fun getNotesByStatuses(statuses: Set<NoteStatus>): List<VoiceNote>
    suspend fun upsertNote(note: VoiceNote)
    suspend fun updateRefinedLocation(
        noteId: String,
        refinedLatitude: Double,
        refinedLongitude: Double,
        updatedAt: Instant = Clock.System.now()
    )
    suspend fun updateReviewContent(
        noteId: String,
        editedText: String,
        targetExistingOsmNoteId: Long?,
        updatedAt: Instant = Clock.System.now()
    )
    suspend fun updateStatus(
        noteId: String,
        status: NoteStatus,
        errorMessage: String? = null,
        updatedAt: Instant = Clock.System.now()
    )
    suspend fun markUploaded(
        noteId: String,
        uploadedOsmNoteId: Long,
        clearAudioPath: Boolean = true,
        uploadedAt: Instant = Clock.System.now()
    )
    suspend fun markDiscarded(
        noteId: String,
        updatedAt: Instant = Clock.System.now()
    )

    /** Notes in the given transcription state, oldest first. */
    suspend fun getNotesByTranscriptionStatus(status: TranscriptionStatus): List<VoiceNote>

    /**
     * Records a transcription outcome. The edited text (and its hashtags) is filled from
     * [rawTranscription] only if it is still blank. Discarded notes are left alone.
     */
    suspend fun applyTranscriptionResult(
        noteId: String,
        rawTranscription: String,
        status: TranscriptionStatus,
        updatedAt: Instant = Clock.System.now()
    )
}

/**
 * Default Room-backed implementation of [VoiceNoteRepository].
 */
class DefaultVoiceNoteRepository(
    private val voiceNoteDao: VoiceNoteDao
) : VoiceNoteRepository {

    override fun observeActiveNotes(): Flow<List<VoiceNote>> =
        voiceNoteDao.observeActiveVoiceNotes().map { list ->
            list.map(VoiceNoteEntity::toDomainModel)
        }

    override fun observeNotesByStatuses(statuses: Set<NoteStatus>): Flow<List<VoiceNote>> =
        voiceNoteDao.observeVoiceNotesByStatuses(statuses.map { it.name }).map { list ->
            list.map(VoiceNoteEntity::toDomainModel)
        }

    override fun observeStagedCount(): Flow<Int> =
        voiceNoteDao.observeStagedNotesCount()

    override fun observeNoteById(noteId: String): Flow<VoiceNote?> =
        voiceNoteDao.observeVoiceNoteById(noteId).map { it?.toDomainModel() }

    override suspend fun getNoteById(noteId: String): VoiceNote? =
        voiceNoteDao.getVoiceNoteById(noteId)?.toDomainModel()

    override suspend fun getNotesByStatuses(statuses: Set<NoteStatus>): List<VoiceNote> =
        voiceNoteDao.getVoiceNotesByStatuses(statuses.map { it.name })
            .map(VoiceNoteEntity::toDomainModel)

    override suspend fun upsertNote(note: VoiceNote) {
        voiceNoteDao.upsertVoiceNote(VoiceNoteEntity.fromDomainModel(note))
    }

    override suspend fun updateRefinedLocation(
        noteId: String,
        refinedLatitude: Double,
        refinedLongitude: Double,
        updatedAt: Instant
    ) {
        voiceNoteDao.updateRefinedCoordinates(
            noteId = noteId,
            refinedLatitude = refinedLatitude,
            refinedLongitude = refinedLongitude,
            updatedAtEpochMillis = updatedAt.toEpochMilliseconds()
        )
    }

    override suspend fun updateReviewContent(
        noteId: String,
        editedText: String,
        targetExistingOsmNoteId: Long?,
        updatedAt: Instant
    ) {
        val hashtagsCsv = VoiceHashtagParser.extractHashtags(editedText).joinToString(",")
        voiceNoteDao.updateEditedReviewDetails(
            noteId = noteId,
            editedText = editedText,
            hashtagsCsv = hashtagsCsv,
            targetExistingOsmNoteId = targetExistingOsmNoteId,
            updatedAtEpochMillis = updatedAt.toEpochMilliseconds()
        )
    }

    override suspend fun updateStatus(
        noteId: String,
        status: NoteStatus,
        errorMessage: String?,
        updatedAt: Instant
    ) {
        voiceNoteDao.updateNoteStatus(
            noteId = noteId,
            newStatus = status.name,
            errorMessage = errorMessage,
            updatedAtEpochMillis = updatedAt.toEpochMilliseconds()
        )
    }

    override suspend fun markUploaded(
        noteId: String,
        uploadedOsmNoteId: Long,
        clearAudioPath: Boolean,
        uploadedAt: Instant
    ) {
        voiceNoteDao.markNoteUploaded(
            noteId = noteId,
            uploadedOsmNoteId = uploadedOsmNoteId,
            uploadedAtEpochMillis = uploadedAt.toEpochMilliseconds(),
            clearAudioPath = clearAudioPath
        )
    }

    override suspend fun markDiscarded(noteId: String, updatedAt: Instant) {
        voiceNoteDao.markNoteDiscarded(
            noteId = noteId,
            updatedAtEpochMillis = updatedAt.toEpochMilliseconds()
        )
    }

    override suspend fun getNotesByTranscriptionStatus(status: TranscriptionStatus): List<VoiceNote> =
        voiceNoteDao.getVoiceNotesByTranscriptionStatus(status.name)
            .map(VoiceNoteEntity::toDomainModel)

    override suspend fun applyTranscriptionResult(
        noteId: String,
        rawTranscription: String,
        status: TranscriptionStatus,
        updatedAt: Instant
    ) {
        val editedText = VoiceHashtagParser.normalizeSpokenHashtags(rawTranscription)
        voiceNoteDao.applyTranscriptionResult(
            noteId = noteId,
            rawTranscription = rawTranscription,
            editedText = editedText,
            hashtagsCsv = VoiceHashtagParser.extractHashtags(editedText).joinToString(","),
            transcriptionStatus = status.name,
            updatedAtEpochMillis = updatedAt.toEpochMilliseconds()
        )
    }
}
