package org.osm.voicenotes.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import org.osm.voicenotes.android.intent.VoiceCaptureIntentParser
import org.osm.voicenotes.android.sync.WorkManagerBackgroundSyncScheduler
import org.osm.voicenotes.core.database.createAndroidVoiceNoteRepository
import org.osm.voicenotes.core.platform.AndroidCaptureNotificationManager
import org.osm.voicenotes.core.platform.PlatformServices
import org.osm.voicenotes.core.ui.OsmVoiceNotesTheme
import org.osm.voicenotes.feature.capture.CaptureVoiceNoteUseCase
import org.osm.voicenotes.feature.capture.VoiceCaptureOverlayScreen
import org.osm.voicenotes.feature.capture.VoiceCaptureViewModel

/**
 * Lightweight transparent-theme Compose activity declared with `showWhenLocked="true"`
 * and `turnScreenOn="true"`, handling Google Assistant App Actions (`shortcuts.xml`),
 * Quick Settings Tile, Widget, and Shortcut capture intents without loading the heavy map screen.
 */
class VoiceCaptureActivity : ComponentActivity() {

    private lateinit var viewModel: VoiceCaptureViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val repository = createAndroidVoiceNoteRepository(applicationContext)
        val platformServices = PlatformServices(
            context = applicationContext,
            backgroundSyncScheduler = WorkManagerBackgroundSyncScheduler(applicationContext)
        )

        val captureUseCase = CaptureVoiceNoteUseCase(
            repository = repository,
            locationProvider = platformServices.locationProvider,
            voiceCaptureEngine = platformServices.voiceCaptureEngine,
            notificationManager = platformServices.captureNotificationManager,
            hapticController = platformServices.hapticFeedbackController,
            settingsStorage = platformServices.settingsStorage
        )
        viewModel = VoiceCaptureViewModel(captureUseCase = captureUseCase)

        val parsedIntent = VoiceCaptureIntentParser.parse(intent)
        viewModel.handleCaptureLaunch(
            preTranscribedText = parsedIntent.preTranscribedText,
            source = parsedIntent.captureSource
        )

        setContent {
            OsmVoiceNotesTheme(darkTheme = true) {
                val state by viewModel.uiState.collectAsState()
                VoiceCaptureOverlayScreen(
                    state = state,
                    onStopAndSaveClick = { viewModel.finishSpeakingNow() },
                    onReviewStagedNoteClick = { noteId ->
                        val reviewIntent = Intent(this, MainActivity::class.java).apply {
                            action = AndroidCaptureNotificationManager.ACTION_REVIEW_NOTE
                            putExtra(AndroidCaptureNotificationManager.EXTRA_NOTE_ID, noteId)
                        }
                        startActivity(reviewIntent)
                        finish()
                    },
                    onDismissClick = {
                        viewModel.dismissOverlay()
                        finish()
                    }
                )
            }
        }
    }
}
