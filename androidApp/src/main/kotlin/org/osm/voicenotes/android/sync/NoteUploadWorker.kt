package org.osm.voicenotes.android.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.osm.voicenotes.core.database.createAndroidVoiceNoteRepository
import org.osm.voicenotes.core.network.KtorOsmNotesApiClient
import org.osm.voicenotes.core.platform.BackgroundSyncScheduler
import org.osm.voicenotes.core.platform.PlatformServices
import org.osm.voicenotes.feature.review.SyncApprovedNotesUseCase
import org.osm.voicenotes.feature.review.SyncOutcome
import java.util.concurrent.TimeUnit

/**
 * Evaluates a batch of [SyncOutcome] results produced by [SyncApprovedNotesUseCase]
 * to determine the appropriate `WorkManager` retry/success policy:
 * - Any [SyncOutcome.RetriableFailure] or [SyncOutcome.QueuedOffline] -> retry with exponential backoff
 * - Otherwise -> success (even if a note requires user re-authentication or failed permanently)
 */
enum class WorkerBatchDecision {
    SUCCESS,
    RETRY_WITH_BACKOFF
}

object NoteSyncOutcomeClassifier {
    fun classifyBatch(outcomes: List<SyncOutcome>): WorkerBatchDecision {
        val shouldRetry = outcomes.any { outcome ->
            outcome is SyncOutcome.RetriableFailure || outcome is SyncOutcome.QueuedOffline
        }
        return if (shouldRetry) {
            WorkerBatchDecision.RETRY_WITH_BACKOFF
        } else {
            WorkerBatchDecision.SUCCESS
        }
    }
}

/**
 * Android `WorkManager` `CoroutineWorker` that runs [SyncApprovedNotesUseCase.syncAllQueuedNotes]
 * whenever `NetworkType.CONNECTED` is satisfied, with exponential backoff on HTTP 429 / 5xx errors
 * and automatic `.m4a` audio file cleanup upon HTTP 200 success.
 */
class NoteUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repository = createAndroidVoiceNoteRepository(applicationContext)
        val scheduler = WorkManagerBackgroundSyncScheduler(applicationContext)
        val platformServices = PlatformServices(
            context = applicationContext,
            backgroundSyncScheduler = scheduler
        )
        val syncUseCase = SyncApprovedNotesUseCase(
            repository = repository,
            osmApiClient = KtorOsmNotesApiClient(),
            voiceCaptureEngine = platformServices.voiceCaptureEngine,
            notificationManager = platformServices.captureNotificationManager,
            backgroundSyncScheduler = scheduler,
            authStorage = platformServices.secureAuthStorage,
            settingsStorage = platformServices.settingsStorage
        )

        val outcomes = syncUseCase.syncAllQueuedNotes(isOnline = true)
        return when (NoteSyncOutcomeClassifier.classifyBatch(outcomes)) {
            WorkerBatchDecision.SUCCESS -> Result.success()
            WorkerBatchDecision.RETRY_WITH_BACKOFF -> Result.retry()
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "osm_voice_notes_upload_sync"
    }
}

/**
 * Type alias matching `NoteSyncWorker` reference in the plan.
 */
typealias NoteSyncWorker = NoteUploadWorker

/**
 * Android [BackgroundSyncScheduler] scheduling [NoteUploadWorker] with `NetworkType.CONNECTED`
 * and `BackoffPolicy.EXPONENTIAL`.
 */
class WorkManagerBackgroundSyncScheduler(
    private val context: Context
) : BackgroundSyncScheduler {

    override fun enqueuePendingUploads() {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<NoteUploadWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    30L,
                    TimeUnit.SECONDS
                )
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(
                    NoteUploadWorker.UNIQUE_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    request
                )
        }
    }
}
