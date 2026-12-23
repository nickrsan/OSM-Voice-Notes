package org.osm.voicenotes.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import org.osm.voicenotes.App
import org.osm.voicenotes.AppNavigator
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
    private lateinit var navigator: AppNavigator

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
        enableEdgeToEdge()

        appContainer = appGraph.appContainer
        appGraph.capturePermissionController.attach(this)
        appGraph.resumePendingTranscriptions()
        pendingSaveSourcePath = savedInstanceState?.getString(STATE_PENDING_SAVE_PATH)
        AppLog.info("Intent", "Main screen opened with action ${intent?.action}")

        handleIncomingDeepLink(intent)

        // A recreated activity keeps the screen it was on; a new one starts where the intent asks.
        navigator = AppNavigator.restore(savedInstanceState?.getStringArrayList(STATE_NAVIGATION))
            ?: AppNavigator().also { openRequestedScreen(intent, it) }
        val deviceSummary = buildDeviceSummary()
        setContent {
            App(
                appContainer = appContainer,
                navigator = navigator,
                onOpenExternalUrl = { url ->
                    runCatching {
                        CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url))
                    }.onFailure { error ->
                        AppLog.warn("Browser", "Unable to open the browser", error)
                    }
                },
                onShareDiagnosticLog = ::shareDiagnosticLog,
                onSaveDiagnosticLog = ::saveDiagnosticLog,
                deviceSummary = deviceSummary
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AppLog.info("Intent", "Main screen received action ${intent.action}")
        handleIncomingDeepLink(intent)
        openRequestedScreen(intent, navigator)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) appContainer.voiceCaptureViewModel.onCaptureScreenHidden()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PENDING_SAVE_PATH, pendingSaveSourcePath)
        outState.putStringArrayList(STATE_NAVIGATION, ArrayList(navigator.save()))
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

    /** A tap on a note's notification (or "Review note" in the quick sheet) opens that note. */
    private fun openRequestedScreen(incoming: Intent?, target: AppNavigator) {
        if (incoming?.action == AndroidCaptureNotificationManager.ACTION_REVIEW_NOTE) {
            val noteId = incoming.getStringExtra(AndroidCaptureNotificationManager.EXTRA_NOTE_ID)
            if (!noteId.isNullOrBlank()) target.openNote(noteId)
        }
    }

    /** Shown on the Diagnostics screen, above the log. */
    private fun buildDeviceSummary(): String {
        val versionName = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }
            .onFailure { AppLog.warn("Diagnostics", "Unable to read the app version", it) }
            .getOrNull()
        return "App ${versionName ?: "unknown"} \u00b7 ${Build.MODEL} \u00b7 Android ${Build.VERSION.RELEASE}"
    }

    private companion object {
        const val STATE_PENDING_SAVE_PATH = "state_pending_log_save_path"
        const val STATE_NAVIGATION = "state_navigation_back_stack"
    }
}
