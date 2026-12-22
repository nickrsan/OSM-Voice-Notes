package org.osm.voicenotes.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import org.osm.voicenotes.App
import org.osm.voicenotes.AppDestination
import org.osm.voicenotes.android.diagnostics.DiagnosticLogSharing
import org.osm.voicenotes.core.platform.AndroidCaptureNotificationManager
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.di.AppContainer
import java.io.File

/**
 * Primary Android application activity hosting the shared Compose Multiplatform `App()` navigation graph,
 * Custom Tabs OAuth 2.0 PKCE browser launch, and deep-link callback handling.
 */
class MainActivity : ComponentActivity() {

    private lateinit var appContainer: AppContainer

    /** Report waiting for the user to pick where to save it; kept across activity recreation. */
    private var pendingSaveSourcePath: String? = null

    private val saveLogLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { destination ->
        val sourcePath = pendingSaveSourcePath
        pendingSaveSourcePath = null
        if (destination != null && sourcePath != null) {
            val saved = DiagnosticLogSharing.copyExportTo(this, File(sourcePath), destination)
            val message = if (saved) "Log saved" else "Unable to save the log"
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        appContainer = appGraph.appContainer
        appGraph.capturePermissionController.attach(this)
        appGraph.resumePendingTranscriptions()
        pendingSaveSourcePath = savedInstanceState?.getString(STATE_PENDING_SAVE_PATH)
        AppLog.info("Intent", "Main screen opened with action ${intent?.action}")

        handleIncomingDeepLink(intent)

        val initialDestination = resolveInitialDestination(intent)
        setContent {
            App(
                appContainer = appContainer,
                initialDestination = initialDestination,
                onOpenExternalUrl = { url ->
                    runCatching {
                        CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url))
                    }.onFailure { error ->
                        AppLog.warn("Browser", "Unable to open the browser", error)
                    }
                },
                onShareDiagnosticLog = ::shareDiagnosticLog,
                onSaveDiagnosticLog = ::saveDiagnosticLog
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AppLog.info("Intent", "Main screen received action ${intent.action}")
        handleIncomingDeepLink(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) appContainer.voiceCaptureViewModel.onCaptureScreenHidden()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PENDING_SAVE_PATH, pendingSaveSourcePath)
    }

    private fun shareDiagnosticLog(filePath: String) {
        runCatching {
            startActivity(DiagnosticLogSharing.buildShareIntent(this, File(filePath)))
        }.onFailure { error ->
            AppLog.warn("Diagnostics", "Unable to share the log", error)
            Toast.makeText(this, "Unable to share the log", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveDiagnosticLog(filePath: String) {
        pendingSaveSourcePath = filePath
        runCatching {
            saveLogLauncher.launch(File(filePath).name)
        }.onFailure { error ->
            AppLog.warn("Diagnostics", "Unable to open the file picker", error)
            Toast.makeText(this, "Unable to save the log", Toast.LENGTH_SHORT).show()
        }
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

    private companion object {
        const val STATE_PENDING_SAVE_PATH = "state_pending_log_save_path"
    }
}
