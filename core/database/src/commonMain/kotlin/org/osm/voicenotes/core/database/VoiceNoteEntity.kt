package org.osm.voicenotes.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.TranscriptionStatus
import org.osm.voicenotes.core.model.VoiceHashtagParser
import org.osm.voicenotes.core.model.VoiceNote

/**
 * Room KMP persistent entity storing a staged, queued, or uploaded OpenStreetMap Voice Note.
 *
 * Indexes `status` and `createdAtEpochMillis` so the review list and background sync worker
 * can query pending notes efficiently without full-table scans.
 */
@Entity(
    tableName = "voice_notes",
    indices = [
        Index(value = ["status"]),
        Index(value = ["createdAtEpochMillis"])
    ]
)
data class VoiceNoteEntity(
    @PrimaryKey
    val id: String,
    val capturedLatitude: Double,
    val capturedLongitude: Double,
    val gpsAccuracyMeters: Float,
    val bearingDegrees: Float?,
    val speedMetersPerSecond: Float?,
    val isMissingFix: Boolean,
    val capturedAtEpochMillis: Long,
    val refinedLatitude: Double,
    val refinedLongitude: Double,
    val rawTranscription: String,
    val editedText: String,
    val audioFilePath: String?,
    val audioDurationMillis: Long?,
    val status: String,
    val captureSource: String,
    val targetExistingOsmNoteId: Long?,
    val uploadedOsmNoteId: Long?,
    val uploadedAtEpochMillis: Long?,
    val lastErrorMessage: String?,
    val photoFilePath: String?,
    val hashtagsCsv: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    /** Name of a [TranscriptionStatus]. Added in database version 2. */
    @ColumnInfo(defaultValue = "'COMPLETED'")
    val transcriptionStatus: String = TranscriptionStatus.COMPLETED.name
) {
    /**
     * Converts this persistence entity into the domain [VoiceNote] model.
     */
    fun toDomainModel(): VoiceNote {
        val hashtags = if (hashtagsCsv.isBlank()) {
            VoiceHashtagParser.extractHashtags(editedText)
        } else {
            hashtagsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
        return VoiceNote(
            id = id,
            capturedLocation = GeoLocation(
                latitude = capturedLatitude,
                longitude = capturedLongitude,
                accuracyMeters = gpsAccuracyMeters,
                bearingDegrees = bearingDegrees,
                speedMetersPerSecond = speedMetersPerSecond,
                capturedAt = Instant.fromEpochMilliseconds(capturedAtEpochMillis),
                isMissingFix = isMissingFix
            ),
            refinedLatitude = refinedLatitude,
            refinedLongitude = refinedLongitude,
            rawTranscription = rawTranscription,
            editedText = editedText,
            audioFilePath = audioFilePath,
            audioDurationMillis = audioDurationMillis,
            status = NoteStatus.valueOf(status),
            captureSource = CaptureSource.valueOf(captureSource),
            targetExistingOsmNoteId = targetExistingOsmNoteId,
            uploadedOsmNoteId = uploadedOsmNoteId,
            uploadedAt = uploadedAtEpochMillis?.let { Instant.fromEpochMilliseconds(it) },
            lastErrorMessage = lastErrorMessage,
            photoFilePath = photoFilePath,
            extractedHashtags = hashtags,
            createdAt = Instant.fromEpochMilliseconds(createdAtEpochMillis),
            updatedAt = Instant.fromEpochMilliseconds(updatedAtEpochMillis),
            transcriptionStatus = TranscriptionStatus.valueOf(transcriptionStatus)
        )
    }

    companion object {
        /**
         * Maps a domain [VoiceNote] into its [VoiceNoteEntity] database representation.
         */
        fun fromDomainModel(note: VoiceNote): VoiceNoteEntity {
            val resolvedHashtags = note.extractedHashtags.ifEmpty {
                VoiceHashtagParser.extractHashtags(note.editedText)
            }
            return VoiceNoteEntity(
                id = note.id,
                capturedLatitude = note.capturedLocation.latitude,
                capturedLongitude = note.capturedLocation.longitude,
                gpsAccuracyMeters = note.capturedLocation.accuracyMeters,
                bearingDegrees = note.capturedLocation.bearingDegrees,
                speedMetersPerSecond = note.capturedLocation.speedMetersPerSecond,
                isMissingFix = note.capturedLocation.isMissingFix,
                capturedAtEpochMillis = note.capturedLocation.capturedAt.toEpochMilliseconds(),
                refinedLatitude = note.refinedLatitude,
                refinedLongitude = note.refinedLongitude,
                rawTranscription = note.rawTranscription,
                editedText = note.editedText,
                audioFilePath = note.audioFilePath,
                audioDurationMillis = note.audioDurationMillis,
                status = note.status.name,
                captureSource = note.captureSource.name,
                targetExistingOsmNoteId = note.targetExistingOsmNoteId,
                uploadedOsmNoteId = note.uploadedOsmNoteId,
                uploadedAtEpochMillis = note.uploadedAt?.toEpochMilliseconds(),
                lastErrorMessage = note.lastErrorMessage,
                photoFilePath = note.photoFilePath,
                hashtagsCsv = resolvedHashtags.joinToString(","),
                createdAtEpochMillis = note.createdAt.toEpochMilliseconds(),
                updatedAtEpochMillis = note.updatedAt.toEpochMilliseconds(),
                transcriptionStatus = note.transcriptionStatus.name
            )
        }
    }
}
