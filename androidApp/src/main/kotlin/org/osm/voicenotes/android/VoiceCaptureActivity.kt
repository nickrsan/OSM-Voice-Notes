package org.osm.voicenotes.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import org.osm.voicenotes.android.intent.VoiceCaptureIntentParser
import org.osm.voicenotes.core.platform.AndroidCaptureNotificationManager
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.LogRedaction
import org.osm.voicenotes.core.ui.OsmVoiceNotesTheme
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

        viewModel = appGraph.appContainer.quickCaptureViewModel
        appGraph.capturePermissionController.attach(this)
        appGraph.resumePendingTranscriptions()

        // A recreated activity (rotation) shows the running session; it does not start another.
        if (savedInstanceState == null) {
            val parsedIntent = VoiceCaptureIntentParser.parse(intent)
            AppLog.info(
                "Intent",
                "Capture requested by ${intent?.action} as ${parsedIntent.captureSource}; supplied text: " +
                    LogRedaction.noteText(parsedIntent.preTranscribedText.orEmpty())
            )
            viewModel.handleCaptureLaunch(
                preTranscribedText = parsedIntent.preTranscribedText,
                source = parsedIntent.captureSource
            )
        }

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
                    },
                    onOpenPermissionSettingsClick = viewModel::openPermissionSettings
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.onCaptureScreenHidden()
    }
}
