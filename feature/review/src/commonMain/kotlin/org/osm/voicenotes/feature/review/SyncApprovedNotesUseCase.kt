package org.osm.voicenotes.feature.review

import kotlinx.datetime.Clock
import org.osm.voicenotes.core.database.VoiceNoteRepository
import org.osm.voicenotes.core.model.NoteStatus
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.network.OsmApiException
import org.osm.voicenotes.core.network.OsmNotesApiClient
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.BackgroundSyncScheduler
import org.osm.voicenotes.core.platform.CaptureNotificationManager
import org.osm.voicenotes.core.platform.LogRedaction
import org.osm.voicenotes.core.platform.SecureAuthStorage
import org.osm.voicenotes.core.platform.SettingsStorage
import org.osm.voicenotes.core.platform.VoiceCaptureEngine

/**
 * Result of attempting to synchronize one or more approved (`QUEUED_FOR_UPLOAD`) voice notes
 * with the OpenStreetMap v0.6 Notes API.
 */
sealed interface SyncOutcome {
    data class Uploaded(
        val noteId: String,
        val remoteOsmNoteId: Long,
        val wasCommentOnExistingNote: Boolean,
        val audioFileDeleted: Boolean
    ) : SyncOutcome

    data class QueuedOffline(
        val noteId: String,
        val reason: String
    ) : SyncOutcome

    data class RequiresAuthentication(
        val noteId: String,
        val message: String
    ) : SyncOutcome

    data class RetriableFailure(
        val noteId: String,
        val message: String
    ) : SyncOutcome

    data class PermanentFailure(
        val noteId: String,
        val message: String
    ) : SyncOutcome
}

/**
 * Coordinates uploading approved voice notes (`QUEUED_FOR_UPLOAD`) to OpenStreetMap API v0.6
 * (either creating a new note or commenting on a nearby open note) and purging the local
 * `.m4a` audio file immediately upon HTTP 200 success.
 */
class SyncApprovedNotesUseCase(
    private val repository: VoiceNoteRepository,
    private val osmApiClient: OsmNotesApiClient,
    private val voiceCaptureEngine: VoiceCaptureEngine,
    private val notificationManager: CaptureNotificationManager,
    private val backgroundSyncScheduler: BackgroundSyncScheduler,
    private val authStorage: SecureAuthStorage,
    private val settingsStorage: SettingsStorage,
    private val clock: Clock = Clock.System
) {

    /**
     * Synchronizes a single approved note by [noteId].
     * If [isOnline] is false, leaves the note in `QUEUED_FOR_UPLOAD` and schedules background sync.
     */
    suspend fun syncSingleNote(
        noteId: String,
        isOnline: Boolean = true
    ): SyncOutcome {
        val note = repository.getNoteById(noteId)
            ?: return SyncOutcome.PermanentFailure(noteId, "Voice note $noteId not found")

        if (note.requiresManualPinPlacement) {
            AppLog.warn("Upload", "Note $noteId blocked: it needs a manual pin")
            return SyncOutcome.PermanentFailure(
                noteId = noteId,
                message = "Manual map pin placement is required before uploading a note without GPS."
            )
        }

        if (!note.hasUploadableText) {
            AppLog.warn("Upload", "Note $noteId blocked: it has no text")
            return SyncOutcome.PermanentFailure(
                noteId = noteId,
                message = "Add text to the note before uploading it."
            )
        }

        // Ensure note is marked QUEUED_FOR_UPLOAD before attempting upload
        if (note.status != NoteStatus.QUEUED_FOR_UPLOAD) {
            repository.updateStatus(
                noteId = noteId,
                status = NoteStatus.QUEUED_FOR_UPLOAD,
                errorMessage = null,
                updatedAt = clock.now()
            )
        }

        if (!isOnline) {
            AppLog.info("Upload", "Note $noteId queued: device is offline")
            backgroundSyncScheduler.enqueuePendingUploads()
            return SyncOutcome.QueuedOffline(
                noteId = noteId,
                reason = "Device is offline. Note queued for automatic upload when connected."
            )
        }

        // The note goes to whichever server is selected now, with a sign-in issued by that server.
        val settings = settingsStorage.settings.value
        val environment = settings.osmEnvironment
        val accessToken = authStorage.currentProfile.value?.accessTokenFor(environment)
        if (accessToken == null) {
            AppLog.warn("Upload", "Note $noteId waiting: not signed in to ${environment.name}")
            val authMsg = "Sign in to ${environment.displayName} to upload approved voice notes."
            repository.updateStatus(
                noteId = noteId,
                status = NoteStatus.QUEUED_FOR_UPLOAD,
                errorMessage = authMsg,
                updatedAt = clock.now()
            )
            return SyncOutcome.RequiresAuthentication(noteId = noteId, message = authMsg)
        }

        repository.updateStatus(
            noteId = noteId,
            status = NoteStatus.UPLOADING,
            errorMessage = null,
            updatedAt = clock.now()
        )

        val targetExistingId = note.targetExistingOsmNoteId
        AppLog.info(
            "Upload",
            "Uploading note $noteId to ${environment.name} " +
                (if (targetExistingId != null) "as a comment on OSM note #$targetExistingId" else "as a new note") +
                " at ${LogRedaction.coordinates(note.refinedLatitude, note.refinedLongitude)}: " +
                LogRedaction.noteText(note.editedText)
        )
        val apiResult = if (targetExistingId != null) {
            osmApiClient.commentOnNote(
                osmNoteId = targetExistingId,
                text = note.editedText,
                accessToken = accessToken,
                environment = environment
            )
        } else {
            osmApiClient.createNote(
                latitude = note.refinedLatitude,
                longitude = note.refinedLongitude,
                text = note.editedText,
                accessToken = accessToken,
                environment = environment
            )
        }

        return apiResult.fold(
            onSuccess = { remoteOsmNoteId ->
                val retainAudio = settings.retainAudioAfterUpload
                var audioDeleted = false
                if (!retainAudio && !note.audioFilePath.isNullOrBlank()) {
                    audioDeleted = voiceCaptureEngine.deleteAudioFile(note.audioFilePath!!)
                }
                AppLog.info("Upload", "Note $noteId uploaded as OSM note #$remoteOsmNoteId; audio deleted: $audioDeleted")

                repository.markUploaded(
                    noteId = note.id,
                    uploadedOsmNoteId = remoteOsmNoteId,
                    clearAudioPath = !retainAudio,
                    uploadedAt = clock.now()
                )
                notificationManager.cancelNoteNotification(note.id)

                SyncOutcome.Uploaded(
                    noteId = note.id,
                    remoteOsmNoteId = remoteOsmNoteId,
                    wasCommentOnExistingNote = targetExistingId != null,
                    audioFileDeleted = audioDeleted
                )
            },
            onFailure = { error ->
                handleUploadFailure(note = note, error = error)
            }
        )
    }

    /**
     * Batch-processes all notes currently in `QUEUED_FOR_UPLOAD` (used by `NoteUploadWorker` / background sync).
     */
    suspend fun syncAllQueuedNotes(isOnline: Boolean = true): List<SyncOutcome> {
        val queuedNotes = repository.getNotesByStatuses(setOf(NoteStatus.QUEUED_FOR_UPLOAD))
        return queuedNotes.map { note ->
            syncSingleNote(noteId = note.id, isOnline = isOnline)
        }
    }

    private suspend fun handleUploadFailure(
        note: VoiceNote,
        error: Throwable
    ): SyncOutcome {
        val apiException = error as? OsmApiException
        val now = clock.now()
        AppLog.warn("Upload", "Upload of note ${note.id} failed (HTTP ${apiException?.httpStatusCode ?: "none"})", error)

        return when {
            apiException?.isUnauthorized == true -> {
                val msg = "OpenStreetMap OAuth token expired (HTTP 401). Please sign in again."
                repository.updateStatus(
                    noteId = note.id,
                    status = NoteStatus.QUEUED_FOR_UPLOAD,
                    errorMessage = msg,
                    updatedAt = now
                )
                SyncOutcome.RequiresAuthentication(noteId = note.id, message = msg)
            }

            apiException == null || apiException.isRetriable -> {
                val msg = error.message ?: "Temporary network or OSM server error; will retry."
                repository.updateStatus(
                    noteId = note.id,
                    status = NoteStatus.QUEUED_FOR_UPLOAD,
                    errorMessage = msg,
                    updatedAt = now
                )
                backgroundSyncScheduler.enqueuePendingUploads()
                SyncOutcome.RetriableFailure(noteId = note.id, message = msg)
            }

            else -> {
                val msg = apiException.message
                repository.updateStatus(
                    noteId = note.id,
                    status = NoteStatus.UPLOAD_FAILED,
                    errorMessage = msg,
                    updatedAt = now
                )
                SyncOutcome.PermanentFailure(noteId = note.id, message = msg)
            }
        }
    }
}
