package org.osm.voicenotes.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.browser.customtabs.CustomTabsIntent
import org.osm.voicenotes.App
import org.osm.voicenotes.AppDestination
import org.osm.voicenotes.android.sync.WorkManagerBackgroundSyncScheduler
import org.osm.voicenotes.core.database.createAndroidVoiceNoteRepository
import org.osm.voicenotes.core.platform.AndroidCaptureNotificationManager
import org.osm.voicenotes.core.platform.PlatformServices
import org.osm.voicenotes.di.AppContainer

/**
 * Primary Android application activity hosting the shared Compose Multiplatform `App()` navigation graph,
 * Custom Tabs OAuth 2.0 PKCE browser launch, and deep-link callback handling.
 */
class MainActivity : ComponentActivity() {

    private lateinit var appContainer: AppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val repository = createAndroidVoiceNoteRepository(applicationContext)
        val syncScheduler = WorkManagerBackgroundSyncScheduler(applicationContext)
        val platformServices = PlatformServices(
            context = applicationContext,
            backgroundSyncScheduler = syncScheduler
        )
        appContainer = AppContainer(
            voiceNoteRepository = repository,
            platformServices = platformServices
        )

        handleIncomingDeepLink(intent)

        val initialDestination = resolveInitialDestination(intent)
        setContent {
            App(
                appContainer = appContainer,
                initialDestination = initialDestination,
                onOpenExternalUrl = { url ->
                    runCatching {
                        CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url))
                    }
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingDeepLink(intent)
    }

    private fun handleIncomingDeepLink(incoming: Intent?) {
        val data = incoming?.data ?: return
        if (data.scheme == "osmvoicenotes" && data.host == "oauth") {
            val code = data.getQueryParameter("code")
            val state = data.getQueryParameter("state")
            if (!code.isNullOrBlank() && !state.isNullOrBlank()) {
                appContainer.osmAuthViewModel.onOAuthRedirectReceived(code = code, state = state)
            }
        }
    }

    private fun resolveInitialDestination(incoming: Intent?): AppDestination {
        if (incoming?.action == AndroidCaptureNotificationManager.ACTION_REVIEW_NOTE) {
            val noteId = incoming.getStringExtra(AndroidCaptureNotificationManager.EXTRA_NOTE_ID)
            if (!noteId.isNullOrBlank()) {
                return AppDestination.NoteReviewDetail(noteId)
            }
        }
        return AppDestination.StagedNotesList
    }
}
