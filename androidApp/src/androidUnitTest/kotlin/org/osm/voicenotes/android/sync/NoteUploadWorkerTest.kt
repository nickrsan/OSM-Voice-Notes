package org.osm.voicenotes.android.sync

import org.osm.voicenotes.feature.review.SyncOutcome
import kotlin.test.Test
import kotlin.test.assertEquals

class NoteUploadWorkerTest {

    @Test
    fun classifierReturnsRetryWithBackoffWhenAnyNoteEncountersRateLimitOrServer5xx() {
        val outcomes = listOf(
            SyncOutcome.Uploaded(
                noteId = "note-1",
                remoteOsmNoteId = 101L,
                wasCommentOnExistingNote = false,
                audioFileDeleted = true
            ),
            SyncOutcome.RetriableFailure(
                noteId = "note-2",
                message = "HTTP 429 rate limit"
            )
        )

        assertEquals(
            WorkerBatchDecision.RETRY_WITH_BACKOFF,
            NoteSyncOutcomeClassifier.classifyBatch(outcomes)
        )
    }

    @Test
    fun classifierReturnsSuccessWhenAllNotesUploadOrRequireUserAuth() {
        val outcomes = listOf(
            SyncOutcome.Uploaded(
                noteId = "note-1",
                remoteOsmNoteId = 101L,
                wasCommentOnExistingNote = false,
                audioFileDeleted = true
            ),
            SyncOutcome.RequiresAuthentication(
                noteId = "note-2",
                message = "HTTP 401 token expired"
            )
        )

        assertEquals(
            WorkerBatchDecision.SUCCESS,
            NoteSyncOutcomeClassifier.classifyBatch(outcomes)
        )
    }
}
