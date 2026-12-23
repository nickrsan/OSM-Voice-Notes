package org.osm.voicenotes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.ui.OsmIcons
import org.osm.voicenotes.core.ui.OsmVoiceNotesTheme
import org.osm.voicenotes.di.AppContainer
import org.osm.voicenotes.feature.auth.OsmAccountScreen
import org.osm.voicenotes.feature.capture.DrivingModeComingSoonScreen
import org.osm.voicenotes.feature.capture.RecordScreen
import org.osm.voicenotes.feature.review.NoteReviewDetailScreen
import org.osm.voicenotes.feature.review.NoteReviewDetailUiState
import org.osm.voicenotes.feature.review.StagedNotesListScreen
import org.osm.voicenotes.feature.settings.DiagnosticsScreen
import org.osm.voicenotes.feature.settings.LogExportAction
import org.osm.voicenotes.feature.settings.SettingsScreen

/**
 * Shared Compose Multiplatform root UI host: the Record, Notes and Settings tabs, and the screens
 * opened from them, across `:feature:capture`, `:feature:review`, `:feature:auth`, and
 * `:feature:settings`.
 *
 * @param navigator Owned by the platform, so that it survives the screen being recreated.
 * @param deviceSummary App version and device, shown on the Diagnostics screen.
 */
@Composable
fun App(
    appContainer: AppContainer,
    navigator: AppNavigator = remember { AppNavigator() },
    onOpenExternalUrl: (String) -> Unit = {},
    onShareDiagnosticLog: (filePath: String) -> Unit = {},
    onSaveDiagnosticLog: (filePath: String) -> Unit = {},
    deviceSummary: String = ""
) {
    val authState by appContainer.osmAuthViewModel.uiState.collectAsState()
    LaunchedEffect(authState.pendingAuthorizationUrl) {
        val url = authState.pendingAuthorizationUrl
        if (!url.isNullOrBlank()) {
            onOpenExternalUrl(url)
            appContainer.osmAuthViewModel.consumePendingAuthorizationUrl()
        }
    }

    val captureViewModel = appContainer.voiceCaptureViewModel
    val destination = navigator.current

    // Leaving the screen that records stops and saves; the card about a finished note is cleared.
    LaunchedEffect(destination) {
        // Driving mode counts as leaving while it has no recording controls (plan step 7).
        if (destination != AppDestination.Record) {
            val capture = captureViewModel.uiState.value
            if (capture.isCapturing) {
                captureViewModel.finishSpeakingNow()
            } else if (!capture.isSaving) {
                captureViewModel.dismissOverlay()
            }
        }
    }

    PlatformBackHandler(enabled = navigator.canGoBack) { navigator.back() }

    OsmVoiceNotesTheme {
        Scaffold(
            // Each screen handles the status bar itself; the navigation bar handles the bottom.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (destination.isTab) AppNavigationBar(destination, navigator::selectTab)
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            ) {
                when (destination) {
                    is AppDestination.Record -> RecordTab(appContainer, navigator)

                    is AppDestination.StagedNotesList -> {
                        val listState by appContainer.stagedNotesListViewModel.uiState.collectAsState()
                        StagedNotesListScreen(
                            state = listState,
                            onSelectFilter = appContainer.stagedNotesListViewModel::selectFilter,
                            onNoteClick = { noteId ->
                                navigator.open(AppDestination.NoteReviewDetail(noteId))
                            }
                        )
                    }

                    is AppDestination.NoteReviewDetail -> {
                        // The only place that loads a note, so it is not requested twice.
                        LaunchedEffect(destination.noteId) {
                            appContainer.noteReviewViewModel.loadNote(destination.noteId)
                        }
                        val reviewState by appContainer.noteReviewViewModel.uiState.collectAsState()
                        NoteReviewDetailScreen(
                            // Never show the previously opened note while this one is loading.
                            state = reviewState.takeIf { it.note?.id == destination.noteId }
                                ?: NoteReviewDetailUiState(),
                            onPinDragged = appContainer.noteReviewViewModel::onPinDragged,
                            onNudgePin = appContainer.noteReviewViewModel::nudgePin,
                            onResetPinToOriginalGps = appContainer.noteReviewViewModel::resetPinToOriginalGps,
                            onEditedTextChanged = appContainer.noteReviewViewModel::onEditedTextChanged,
                            onSelectTargetExistingNote = appContainer.noteReviewViewModel::selectTargetExistingOsmNote,
                            onToggleAudioPlayback = appContainer.noteReviewViewModel::toggleAudioPlayback,
                            onSeekAudio = appContainer.noteReviewViewModel::seekAudio,
                            onApproveAndUploadClick = {
                                appContainer.noteReviewViewModel.approveAndUpload(isOnline = true)
                            },
                            onDiscardNoteClick = {
                                appContainer.noteReviewViewModel.discardNote()
                                navigator.back()
                            },
                            onBackClick = { navigator.back() },
                            onRegenerateTagSuggestions = appContainer.noteReviewViewModel::regenerateTagSuggestions,
                            onSelectPresetBundle = appContainer.noteReviewViewModel::selectPresetBundle,
                            onToggleSuggestedTag = appContainer.noteReviewViewModel::toggleSuggestedTag,
                            onAddOrUpdateCustomTag = appContainer.noteReviewViewModel::addOrUpdateCustomTag,
                            onRemoveSelectedTag = appContainer.noteReviewViewModel::removeSelectedTag,
                            onSelectTagUploadTargetNewNode = appContainer.noteReviewViewModel::selectTagUploadTargetNewNode,
                            onSelectTagUploadTargetExistingElement = appContainer.noteReviewViewModel::selectTagUploadTargetExistingElement,
                            onSelectTagUploadDisposition = appContainer.noteReviewViewModel::selectTagUploadDisposition,
                            onUploadSelectedTagsClick = {
                                appContainer.noteReviewViewModel.uploadSelectedTags(isOnline = true)
                            },
                            onOpenWikiUrl = onOpenExternalUrl,
                            onTranscribeAgainClick = appContainer.noteReviewViewModel::transcribeAgain
                        )
                    }

                    is AppDestination.OsmAccount -> {
                        OsmAccountScreen(
                            state = authState,
                            onLoginClick = appContainer.osmAuthViewModel::startOAuthLogin,
                            onLogoutClick = appContainer.osmAuthViewModel::logout,
                            onSelectEnvironment = appContainer.osmAuthViewModel::selectEnvironment,
                            onBackClick = { navigator.back() }
                        )
                    }

                    is AppDestination.Settings -> {
                        val settings by appContainer.settingsViewModel.settings.collectAsState()
                        SettingsScreen(
                            settings = settings,
                            accountName = authState.signedInProfile?.displayName,
                            onSelectEnvironment = appContainer.settingsViewModel::setOsmEnvironment,
                            onTogglePostCaptureNotification = appContainer.settingsViewModel::setPostCaptureNotificationEnabled,
                            onUpdateOfflineCacheMegabytes = appContainer.settingsViewModel::setOfflineTileCacheMaxMegabytes,
                            onToggleRetainAudioAfterUpload = appContainer.settingsViewModel::setRetainAudioAfterUpload,
                            onOpenAccountClick = { navigator.open(AppDestination.OsmAccount) },
                            onToggleAiTagSuggestions = appContainer.settingsViewModel::setAiTagSuggestionsEnabled,
                            onSelectAiModelMode = appContainer.settingsViewModel::setOnDeviceAiModelMode,
                            onDownloadOptionalAiModel = {
                                appContainer.settingsViewModel.downloadOptionalMediaPipeModel()
                            },
                            onToggleAutoStopOnSilence = appContainer.settingsViewModel::setAutoStopOnSilenceEnabled,
                            onSelectSilenceTimeoutSeconds = appContainer.settingsViewModel::setSilenceTimeoutSeconds,
                            onToggleCaptureSoundCues = appContainer.settingsViewModel::setCaptureSoundCuesEnabled,
                            onOpenDiagnosticsClick = { navigator.open(AppDestination.Diagnostics) }
                        )
                    }

                    is AppDestination.Diagnostics -> {
                        val diagnosticsViewModel = appContainer.diagnosticsViewModel
                        val diagnosticsState by diagnosticsViewModel.uiState.collectAsState()
                        val settings by appContainer.settingsViewModel.settings.collectAsState()

                        LaunchedEffect(Unit) { diagnosticsViewModel.refresh() }
                        LaunchedEffect(diagnosticsState.pendingExport) {
                            val export = diagnosticsState.pendingExport ?: return@LaunchedEffect
                            when (export.action) {
                                LogExportAction.SHARE -> onShareDiagnosticLog(export.filePath)
                                LogExportAction.SAVE -> onSaveDiagnosticLog(export.filePath)
                            }
                            diagnosticsViewModel.consumePendingExport()
                        }

                        DiagnosticsScreen(
                            state = diagnosticsState,
                            isFullDetailEnabled = settings.diagnosticFullDetailEnabled,
                            onToggleFullDetail = appContainer.settingsViewModel::setDiagnosticFullDetailEnabled,
                            onShareClick = diagnosticsViewModel::shareLog,
                            onSaveClick = diagnosticsViewModel::saveLog,
                            onClearClick = diagnosticsViewModel::clearLog,
                            onBackClick = { navigator.back() },
                            deviceSummary = deviceSummary
                        )
                    }

                    is AppDestination.DrivingMode -> {
                        DrivingModeComingSoonScreen(onBackClick = { navigator.back() })
                    }
                }
            }
        }
    }
}

/** The Record tab, connected to the in-app capture view model. */
@Composable
private fun RecordTab(appContainer: AppContainer, navigator: AppNavigator) {
    val captureViewModel = appContainer.voiceCaptureViewModel
    val captureState by captureViewModel.uiState.collectAsState()
    val settings by appContainer.settingsViewModel.settings.collectAsState()
    val permissionStatus by appContainer.platformServices.capturePermissionController.status.collectAsState()

    LaunchedEffect(permissionStatus.locationGranted) { captureViewModel.refreshIdleLocation() }

    RecordScreen(
        state = captureState,
        environment = settings.osmEnvironment,
        permissionStatus = permissionStatus,
        silenceTimeoutSeconds = settings.silenceTimeoutSeconds.takeIf { settings.autoStopOnSilenceEnabled },
        onRecordClick = {
            captureViewModel.handleCaptureLaunch(
                preTranscribedText = null,
                source = CaptureSource.IN_APP_BUTTON
            )
        },
        onStopClick = captureViewModel::finishSpeakingNow,
        onCancelClick = captureViewModel::dismissOverlay,
        onReviewNoteClick = { noteId -> navigator.openNote(noteId) },
        onOpenPermissionSettingsClick = captureViewModel::openPermissionSettings,
        onDrivingModeClick = { navigator.open(AppDestination.DrivingMode) }
    )
}

@Composable
private fun AppNavigationBar(selected: AppDestination, onSelect: (AppDestination) -> Unit) {
    val tabs = listOf(
        Triple(AppDestination.Record, "Record", OsmIcons.Mic),
        Triple(AppDestination.StagedNotesList, "Notes", OsmIcons.NotesList),
        Triple(AppDestination.Settings, "Settings", OsmIcons.Settings)
    )
    NavigationBar {
        tabs.forEach { (tab, label, icon) ->
            NavigationBarItem(
                selected = selected == tab,
                onClick = { onSelect(tab) },
                icon = { Icon(icon, contentDescription = null) },
                label = { Text(label) },
                modifier = Modifier.semantics { contentDescription = "$label tab" }
            )
        }
    }
}
