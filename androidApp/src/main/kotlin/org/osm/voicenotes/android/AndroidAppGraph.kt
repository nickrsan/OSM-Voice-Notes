package org.osm.voicenotes.android

import android.content.Context
import org.osm.voicenotes.android.permission.ActivityCapturePermissionController
import org.osm.voicenotes.android.sync.WorkManagerBackgroundSyncScheduler
import org.osm.voicenotes.core.database.createAndroidVoiceNoteRepository
import org.osm.voicenotes.core.model.OsmOAuthClientIds
import org.osm.voicenotes.core.platform.DiagnosticLogStore
import org.osm.voicenotes.core.platform.PlatformServices
import org.osm.voicenotes.di.AppContainer

/**
 * The one set of long-lived objects shared by every Android entry point (activities and workers).
 *
 * Sharing matters: a note written through one Room instance is not seen by the `Flow`s of another,
 * so two separate instances would leave lists out of date.
 *
 * Everything is created on first use, so that a process started only for a widget stays cheap.
 */
class AndroidAppGraph(
    context: Context,
    diagnosticLogStore: DiagnosticLogStore
) {
    private val appContext = context.applicationContext

    /** Activities attach themselves to this, so that it can show permission dialogs. */
    val capturePermissionController: ActivityCapturePermissionController by lazy {
        ActivityCapturePermissionController(appContext)
    }

    private val platformServicesLazy = lazy {
        PlatformServices(
            context = appContext,
            backgroundSyncScheduler = WorkManagerBackgroundSyncScheduler(appContext),
            diagnosticLogStore = diagnosticLogStore,
            capturePermissionController = capturePermissionController
        )
    }

    val platformServices: PlatformServices by platformServicesLazy

    val appContainer: AppContainer by lazy {
        AppContainer(
            voiceNoteRepository = createAndroidVoiceNoteRepository(appContext),
            platformServices = platformServices,
            // Compiled in by androidApp/build.gradle.kts from the build machine's configuration.
            oauthClientIds = OsmOAuthClientIds(
                sandbox = BuildConfig.OSM_SANDBOX_OAUTH_CLIENT_ID,
                production = BuildConfig.OSM_PRODUCTION_OAUTH_CLIENT_ID
            )
        )
    }

    private var hasResumedTranscriptions = false

    /**
     * Finishes transcriptions left over from an earlier run, once per process. Activities call
     * this rather than the worker, because speech recognition is meant for a visible app.
     */
    fun resumePendingTranscriptions() {
        if (hasResumedTranscriptions) return
        hasResumedTranscriptions = true
        appContainer.resumePendingTranscriptions()
    }

    /**
     * The user's "log full detail" setting. Answers false (redacted) until the settings have been
     * loaded, and never triggers that loading itself because it is asked from inside logging calls.
     */
    val isDiagnosticFullDetailEnabled: Boolean
        get() = platformServicesLazy.isInitialized() &&
            platformServices.settingsStorage.settings.value.diagnosticFullDetailEnabled
}
