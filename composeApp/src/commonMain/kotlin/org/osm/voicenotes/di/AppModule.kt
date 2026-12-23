package org.osm.voicenotes.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.osm.voicenotes.core.database.VoiceNoteRepository
import org.osm.voicenotes.core.model.OsmOAuthClientIds
import org.osm.voicenotes.core.network.KtorOsmElementApiClient
import org.osm.voicenotes.core.network.KtorOsmNotesApiClient
import org.osm.voicenotes.core.network.OsmAuthManager
import org.osm.voicenotes.core.network.OsmElementApiClient
import org.osm.voicenotes.core.network.OsmNotesApiClient
import org.osm.voicenotes.core.network.OsmOAuthClient
import org.osm.voicenotes.core.platform.PlatformServices
import org.osm.voicenotes.core.platform.TranscriptionScheduler
import org.osm.voicenotes.feature.auth.OsmAuthViewModel
import org.osm.voicenotes.feature.capture.CaptureVoiceNoteUseCase
import org.osm.voicenotes.feature.capture.TranscribeStagedNotesUseCase
import org.osm.voicenotes.feature.capture.VoiceCaptureViewModel
import org.osm.voicenotes.feature.review.NoteReviewViewModel
import org.osm.voicenotes.feature.review.StagedNotesListViewModel
import org.osm.voicenotes.feature.review.SyncApprovedNotesUseCase
import org.osm.voicenotes.feature.settings.DiagnosticsViewModel
import org.osm.voicenotes.feature.settings.SettingsViewModel

/**
 * Shared dependency container assembling all domain use cases and ViewModels across
 * `:core:*` and `:feature:*` modules for both Android and iOS.
 */
class AppContainer(
    val voiceNoteRepository: VoiceNoteRepository,
    val platformServices: PlatformServices,
    /** Supplied by the platform from its build configuration; blank IDs disable signing in. */
    private val oauthClientIds: OsmOAuthClientIds = OsmOAuthClientIds(),
    val osmNotesApiClient: OsmNotesApiClient = KtorOsmNotesApiClient(),
    val osmElementApiClient: OsmElementApiClient = KtorOsmElementApiClient(),
    val osmOAuthClient: OsmOAuthClient = OsmAuthManager(
        authStorage = platformServices.secureAuthStorage
    ),
    private val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    val transcribeStagedNotesUseCase: TranscribeStagedNotesUseCase by lazy {
        TranscribeStagedNotesUseCase(
            repository = voiceNoteRepository,
            speechTranscriber = platformServices.speechTranscriber
        )
    }

    /** Transcribes in the background; the use case keeps the requests in order. */
    val transcriptionScheduler = TranscriptionScheduler { noteId ->
        appScope.launch { transcribeStagedNotesUseCase.transcribeNote(noteId) }
    }

    /** Picks up notes that were still waiting for text when the app last closed. */
    fun resumePendingTranscriptions() {
        appScope.launch { transcribeStagedNotesUseCase.transcribeAllPending() }
    }

    val captureVoiceNoteUseCase: CaptureVoiceNoteUseCase by lazy {
        CaptureVoiceNoteUseCase(
            repository = voiceNoteRepository,
            locationProvider = platformServices.locationProvider,
            voiceCaptureEngine = platformServices.voiceCaptureEngine,
            notificationManager = platformServices.captureNotificationManager,
            hapticController = platformServices.hapticFeedbackController,
            settingsStorage = platformServices.settingsStorage,
            transcriptionScheduler = transcriptionScheduler
        )
    }

    val syncApprovedNotesUseCase: SyncApprovedNotesUseCase by lazy {
        SyncApprovedNotesUseCase(
            repository = voiceNoteRepository,
            osmApiClient = osmNotesApiClient,
            voiceCaptureEngine = platformServices.voiceCaptureEngine,
            notificationManager = platformServices.captureNotificationManager,
            backgroundSyncScheduler = platformServices.backgroundSyncScheduler,
            authStorage = platformServices.secureAuthStorage,
            settingsStorage = platformServices.settingsStorage
        )
    }

    val stagedNotesListViewModel: StagedNotesListViewModel by lazy {
        StagedNotesListViewModel(
            repository = voiceNoteRepository,
            settingsStorage = platformServices.settingsStorage,
            scope = appScope
        )
    }

    val noteReviewViewModel: NoteReviewViewModel by lazy {
        NoteReviewViewModel(
            repository = voiceNoteRepository,
            osmApiClient = osmNotesApiClient,
            audioFilePlayer = platformServices.audioFilePlayer,
            voiceCaptureEngine = platformServices.voiceCaptureEngine,
            notificationManager = platformServices.captureNotificationManager,
            settingsStorage = platformServices.settingsStorage,
            syncApprovedNotesUseCase = syncApprovedNotesUseCase,
            osmElementApiClient = osmElementApiClient,
            tagSuggestionEngine = platformServices.tagSuggestionEngine,
            authStorage = platformServices.secureAuthStorage,
            transcriptionScheduler = transcriptionScheduler,
            scope = appScope
        )
    }

    val voiceCaptureViewModel: VoiceCaptureViewModel by lazy { createVoiceCaptureViewModel() }

    /**
     * State of the quick capture sheet (icon, tile, widget, shortcut). It lives here rather than in
     * its activity, so that rotating the phone does not lose or restart the recording.
     */
    val quickCaptureViewModel: VoiceCaptureViewModel by lazy { createVoiceCaptureViewModel() }

    private fun createVoiceCaptureViewModel() = VoiceCaptureViewModel(
        captureUseCase = captureVoiceNoteUseCase,
        permissionController = platformServices.capturePermissionController,
        scope = appScope
    )

    val osmAuthViewModel: OsmAuthViewModel by lazy {
        OsmAuthViewModel(
            oauthClient = osmOAuthClient,
            authStorage = platformServices.secureAuthStorage,
            settingsStorage = platformServices.settingsStorage,
            oauthClientIds = oauthClientIds,
            scope = appScope
        )
    }

    val settingsViewModel: SettingsViewModel by lazy {
        SettingsViewModel(
            settingsStorage = platformServices.settingsStorage,
            tagSuggestionEngine = platformServices.tagSuggestionEngine,
            scope = appScope
        )
    }

    val diagnosticsViewModel: DiagnosticsViewModel by lazy {
        DiagnosticsViewModel(
            logStore = platformServices.diagnosticLogStore,
            scope = appScope
        )
    }
}
