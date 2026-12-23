package org.osm.voicenotes.android

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
 * and `turnScreenOn="true"`, handling the "Record Note" launcher icon, Quick Settings Tile,
 * Widget, Shortcut, and shared-text capture intents without loading the heavy map screen.
 */
class VoiceCaptureActivity : ComponentActivity() {

    private lateinit var viewModel: VoiceCaptureViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Light status bar icons, because the sheet dims whatever is behind it.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))

        viewModel = appGraph.appContainer.quickCaptureViewModel
        appGraph.capturePermissionController.attach(this)
        appGraph.resumePendingTranscriptions()

        // A recreated activity (rotation) shows the running session; it does not start another.
        if (savedInstanceState == null) startCapture(intent)

        setContent {
            OsmVoiceNotesTheme(paintBackground = false) {
                val state by viewModel.uiState.collectAsState()
                val settings by appGraph.platformServices.settingsStorage.settings.collectAsState()
                VoiceCaptureOverlayScreen(
                    state = state,
                    onStopAndSaveClick = { viewModel.finishSpeakingNow() },
                    onReviewStagedNoteClick = { noteId ->
                        val reviewIntent = Intent(this, MainActivity::class.java).apply {
                            action = AndroidCaptureNotificationManager.ACTION_REVIEW_NOTE
                            putExtra(AndroidCaptureNotificationManager.EXTRA_NOTE_ID, noteId)
                            // The review screen belongs to the main app's task, not the capture task.
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                            )
                        }
                        startActivity(reviewIntent)
                        finish()
                    },
                    onDismissClick = {
                        viewModel.dismissOverlay()
                        finish()
                    },
                    onOpenPermissionSettingsClick = viewModel::openPermissionSettings,
                    environment = settings.osmEnvironment,
                    silenceTimeoutSeconds = settings.silenceTimeoutSeconds
                        .takeIf { settings.autoStopOnSilenceEnabled }
                )
            }
        }
    }

    /** Another launch while this screen already exists, e.g. a second tap on "Record Note". */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startCapture(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.onCaptureScreenHidden()
    }

    private fun startCapture(captureIntent: Intent?) {
        val parsedIntent = VoiceCaptureIntentParser.parse(captureIntent)
        AppLog.info(
            "Intent",
            "Capture requested by ${captureIntent?.action} as ${parsedIntent.captureSource}; supplied text: " +
                LogRedaction.noteText(parsedIntent.preTranscribedText.orEmpty())
        )
        viewModel.handleCaptureLaunch(
            preTranscribedText = parsedIntent.preTranscribedText,
            source = parsedIntent.captureSource
        )
    }
}
