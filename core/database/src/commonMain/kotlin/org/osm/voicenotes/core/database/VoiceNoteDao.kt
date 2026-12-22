package org.osm.voicenotes.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for managing staged, queued, and uploaded voice notes in Room KMP.
 */
@Dao
interface VoiceNoteDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVoiceNote(entity: VoiceNoteEntity)

    @Update
    suspend fun updateVoiceNote(entity: VoiceNoteEntity)

    @Query("SELECT * FROM voice_notes WHERE id = :noteId LIMIT 1")
    suspend fun getVoiceNoteById(noteId: String): VoiceNoteEntity?

    @Query("SELECT * FROM voice_notes WHERE id = :noteId LIMIT 1")
    fun observeVoiceNoteById(noteId: String): Flow<VoiceNoteEntity?>

    @Query("SELECT * FROM voice_notes WHERE status != 'DISCARDED' ORDER BY createdAtEpochMillis DESC")
    fun observeActiveVoiceNotes(): Flow<List<VoiceNoteEntity>>

    @Query("SELECT * FROM voice_notes WHERE status IN (:statuses) ORDER BY createdAtEpochMillis DESC")
    fun observeVoiceNotesByStatuses(statuses: List<String>): Flow<List<VoiceNoteEntity>>

    @Query("SELECT * FROM voice_notes WHERE status IN (:statuses) ORDER BY createdAtEpochMillis ASC")
    suspend fun getVoiceNotesByStatuses(statuses: List<String>): List<VoiceNoteEntity>

    @Query("SELECT COUNT(*) FROM voice_notes WHERE status = 'STAGED_NEEDS_REVIEW'")
    fun observeStagedNotesCount(): Flow<Int>

    @Query(
        """
        UPDATE voice_notes
        SET refinedLatitude = :refinedLatitude,
            refinedLongitude = :refinedLongitude,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :noteId
        """
    )
    suspend fun updateRefinedCoordinates(
        noteId: String,
        refinedLatitude: Double,
        refinedLongitude: Double,
        updatedAtEpochMillis: Long
    )

    @Query(
        """
        UPDATE voice_notes
        SET editedText = :editedText,
            hashtagsCsv = :hashtagsCsv,
            targetExistingOsmNoteId = :targetExistingOsmNoteId,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :noteId
        """
    )
    suspend fun updateEditedReviewDetails(
        noteId: String,
        editedText: String,
        hashtagsCsv: String,
        targetExistingOsmNoteId: Long?,
        updatedAtEpochMillis: Long
    )

    @Query(
        """
        UPDATE voice_notes
        SET status = :newStatus,
            lastErrorMessage = :errorMessage,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :noteId
        """
    )
    suspend fun updateNoteStatus(
        noteId: String,
        newStatus: String,
        errorMessage: String?,
        updatedAtEpochMillis: Long
    )

    @Query("SELECT * FROM voice_notes WHERE transcriptionStatus = :transcriptionStatus ORDER BY createdAtEpochMillis ASC")
    suspend fun getVoiceNotesByTranscriptionStatus(transcriptionStatus: String): List<VoiceNoteEntity>

    /**
     * Stores the outcome of a transcription. `editedText` and its hashtags are filled only while
     * blank, so that text typed by hand is never overwritten. SQLite evaluates every right-hand
     * side against the row as it was, so both `CASE`s see the old `editedText`.
     */
    @Query(
        """
        UPDATE voice_notes
        SET rawTranscription = :rawTranscription,
            transcriptionStatus = :transcriptionStatus,
            editedText = CASE WHEN TRIM(editedText, char(32, 9, 10, 13)) = '' THEN :editedText ELSE editedText END,
            hashtagsCsv = CASE WHEN TRIM(editedText, char(32, 9, 10, 13)) = '' THEN :hashtagsCsv ELSE hashtagsCsv END,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :noteId AND status != 'DISCARDED'
        """
    )
    suspend fun applyTranscriptionResult(
        noteId: String,
        rawTranscription: String,
        editedText: String,
        hashtagsCsv: String,
        transcriptionStatus: String,
        updatedAtEpochMillis: Long
    )

    /**
     * Atomically transitions a note to `UPLOADED`, records the remote [uploadedOsmNoteId],
     * and clears `audioFilePath` (when [clearAudioPath] is true) after the `.m4a` file is deleted.
     */
    @Query(
        """
        UPDATE voice_notes
        SET status = 'UPLOADED',
            uploadedOsmNoteId = :uploadedOsmNoteId,
            uploadedAtEpochMillis = :uploadedAtEpochMillis,
            audioFilePath = CASE WHEN :clearAudioPath THEN NULL ELSE audioFilePath END,
            lastErrorMessage = NULL,
            updatedAtEpochMillis = :uploadedAtEpochMillis
        WHERE id = :noteId
        """
    )
    suspend fun markNoteUploaded(
        noteId: String,
        uploadedOsmNoteId: Long,
        uploadedAtEpochMillis: Long,
        clearAudioPath: Boolean = true
    )

    /**
     * Marks a note as `DISCARDED` and clears its local `audioFilePath` reference.
     */
    @Query(
        """
        UPDATE voice_notes
        SET status = 'DISCARDED',
            audioFilePath = NULL,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :noteId
        """
    )
    suspend fun markNoteDiscarded(
        noteId: String,
        updatedAtEpochMillis: Long
    )

    @Query("DELETE FROM voice_notes WHERE id = :noteId")
    suspend fun deleteNoteById(noteId: String)
}
