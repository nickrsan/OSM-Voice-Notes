package org.osm.voicenotes.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.osm.voicenotes.core.database.VoiceNoteRepository
import org.osm.voicenotes.core.network.KtorOsmElementApiClient
import org.osm.voicenotes.core.network.KtorOsmNotesApiClient
import org.osm.voicenotes.core.network.OsmAuthManager
import org.osm.voicenotes.core.network.OsmElementApiClient
import org.osm.voicenotes.core.network.OsmNotesApiClient
import org.osm.voicenotes.core.network.OsmOAuthClient
import org.osm.voicenotes.core.platform.PlatformServices
import org.osm.voicenotes.feature.auth.OsmAuthViewModel
import org.osm.voicenotes.feature.capture.CaptureVoiceNoteUseCase
import org.osm.voicenotes.feature.capture.VoiceCaptureViewModel
import org.osm.voicenotes.feature.review.NoteReviewViewModel
import org.osm.voicenotes.feature.review.StagedNotesListViewModel
import org.osm.voicenotes.feature.review.SyncApprovedNotesUseCase
import org.osm.voicenotes.feature.settings.SettingsViewModel

/**
 * Shared dependency container assembling all domain use cases and ViewModels across
 * `:core:*` and `:feature:*` modules for both Android and iOS.
 */
class AppContainer(
    val voiceNoteRepository: VoiceNoteRepository,
    val platformServices: PlatformServices,
    val osmNotesApiClient: OsmNotesApiClient = KtorOsmNotesApiClient(),
    val osmElementApiClient: OsmElementApiClient = KtorOsmElementApiClient(),
    val osmOAuthClient: OsmOAuthClient = OsmAuthManager(
        authStorage = platformServices.secureAuthStorage
    ),
    private val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    val captureVoiceNoteUseCase: CaptureVoiceNoteUseCase by lazy {
        CaptureVoiceNoteUseCase(
            repository = voiceNoteRepository,
            locationProvider = platformServices.locationProvider,
            voiceCaptureEngine = platformServices.voiceCaptureEngine,
            notificationManager = platformServices.captureNotificationManager,
            hapticController = platformServices.hapticFeedbackController,
            settingsStorage = platformServices.settingsStorage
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
            scope = appScope
        )
    }

    val voiceCaptureViewModel: VoiceCaptureViewModel by lazy {
        VoiceCaptureViewModel(
            captureUseCase = captureVoiceNoteUseCase,
            scope = appScope
        )
    }

    val osmAuthViewModel: OsmAuthViewModel by lazy {
        OsmAuthViewModel(
            oauthClient = osmOAuthClient,
            authStorage = platformServices.secureAuthStorage,
            settingsStorage = platformServices.settingsStorage,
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
}
