package org.osm.voicenotes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.ui.OsmVoiceNotesTheme
import org.osm.voicenotes.di.AppContainer
import org.osm.voicenotes.feature.auth.OsmAccountScreen
import org.osm.voicenotes.feature.capture.VoiceCaptureOverlayScreen
import org.osm.voicenotes.feature.review.NoteReviewDetailScreen
import org.osm.voicenotes.feature.review.StagedNotesListScreen
import org.osm.voicenotes.feature.settings.DiagnosticsScreen
import org.osm.voicenotes.feature.settings.LogExportAction
import org.osm.voicenotes.feature.settings.SettingsScreen

/**
 * Type-safe navigation destinations across the vertical feature modules in `:composeApp`.
 */
sealed interface AppDestination {
    data object StagedNotesList : AppDestination
    data object VoiceCaptureOverlay : AppDestination
    data class NoteReviewDetail(val noteId: String) : AppDestination
    data object OsmAccount : AppDestination
    data object Settings : AppDestination
    data object Diagnostics : AppDestination
}

/**
 * Shared Compose Multiplatform root UI host routing between `:feature:review`,
 * `:feature:capture`, `:feature:auth`, and `:feature:settings`.
 */
@Composable
fun App(
    appContainer: AppContainer,
    initialDestination: AppDestination = AppDestination.StagedNotesList,
    onOpenExternalUrl: (String) -> Unit = {},
    onShareDiagnosticLog: (filePath: String) -> Unit = {},
    onSaveDiagnosticLog: (filePath: String) -> Unit = {}
) {
    var currentDestination by remember(initialDestination) {
        // After the screen is recreated (rotation), a running recording must stay reachable.
        val isRecording = appContainer.voiceCaptureViewModel.uiState.value.isCapturing
        mutableStateOf(if (isRecording) AppDestination.VoiceCaptureOverlay else initialDestination)
    }

    val authState by appContainer.osmAuthViewModel.uiState.collectAsState()
    LaunchedEffect(authState.pendingAuthorizationUrl) {
        val url = authState.pendingAuthorizationUrl
        if (!url.isNullOrBlank()) {
            onOpenExternalUrl(url)
            appContainer.osmAuthViewModel.consumePendingAuthorizationUrl()
        }
    }

    OsmVoiceNotesTheme(
        darkTheme = currentDestination is AppDestination.VoiceCaptureOverlay
    ) {
        when (val destination = currentDestination) {
            is AppDestination.StagedNotesList -> {
                val listState by appContainer.stagedNotesListViewModel.uiState.collectAsState()
                StagedNotesListScreen(
                    state = listState,
                    onSelectFilter = appContainer.stagedNotesListViewModel::selectFilter,
                    onNoteClick = { noteId ->
                        appContainer.noteReviewViewModel.loadNote(noteId)
                        currentDestination = AppDestination.NoteReviewDetail(noteId)
                    },
                    onLaunchVoiceCaptureClick = {
                        appContainer.voiceCaptureViewModel.handleCaptureLaunch(
                            preTranscribedText = null,
                            source = CaptureSource.IN_APP_BUTTON
                        )
                        currentDestination = AppDestination.VoiceCaptureOverlay
                    },
                    onOpenAccountClick = {
                        currentDestination = AppDestination.OsmAccount
                    },
                    onOpenSettingsClick = {
                        currentDestination = AppDestination.Settings
                    }
                )
            }

            is AppDestination.VoiceCaptureOverlay -> {
                val captureState by appContainer.voiceCaptureViewModel.uiState.collectAsState()
                VoiceCaptureOverlayScreen(
                    state = captureState,
                    onStopAndSaveClick = appContainer.voiceCaptureViewModel::finishSpeakingNow,
                    onReviewStagedNoteClick = { noteId ->
                        appContainer.noteReviewViewModel.loadNote(noteId)
                        currentDestination = AppDestination.NoteReviewDetail(noteId)
                    },
                    onDismissClick = {
                        appContainer.voiceCaptureViewModel.dismissOverlay()
                        currentDestination = AppDestination.StagedNotesList
                    },
                    onOpenPermissionSettingsClick = appContainer.voiceCaptureViewModel::openPermissionSettings
                )
            }

            is AppDestination.NoteReviewDetail -> {
                LaunchedEffect(destination.noteId) {
                    appContainer.noteReviewViewModel.loadNote(destination.noteId)
                }
                val reviewState by appContainer.noteReviewViewModel.uiState.collectAsState()
                NoteReviewDetailScreen(
                    state = reviewState,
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
                        currentDestination = AppDestination.StagedNotesList
                    },
                    onBackClick = {
                        currentDestination = AppDestination.StagedNotesList
                    },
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
                    onBackClick = {
                        currentDestination = AppDestination.StagedNotesList
                    }
                )
            }

            is AppDestination.Settings -> {
                val settings by appContainer.settingsViewModel.settings.collectAsState()
                SettingsScreen(
                    settings = settings,
                    onSelectEnvironment = appContainer.settingsViewModel::setOsmEnvironment,
                    onTogglePostCaptureNotification = appContainer.settingsViewModel::setPostCaptureNotificationEnabled,
                    onUpdateOfflineCacheMegabytes = appContainer.settingsViewModel::setOfflineTileCacheMaxMegabytes,
                    onToggleRetainAudioAfterUpload = appContainer.settingsViewModel::setRetainAudioAfterUpload,
                    onToggleAiTagSuggestions = appContainer.settingsViewModel::setAiTagSuggestionsEnabled,
                    onSelectAiModelMode = appContainer.settingsViewModel::setOnDeviceAiModelMode,
                    onDownloadOptionalAiModel = {
                        appContainer.settingsViewModel.downloadOptionalMediaPipeModel()
                    },
                    onToggleAutoStopOnSilence = appContainer.settingsViewModel::setAutoStopOnSilenceEnabled,
                    onSelectSilenceTimeoutSeconds = appContainer.settingsViewModel::setSilenceTimeoutSeconds,
                    onToggleCaptureSoundCues = appContainer.settingsViewModel::setCaptureSoundCuesEnabled,
                    onOpenDiagnosticsClick = {
                        currentDestination = AppDestination.Diagnostics
                    },
                    onBackClick = {
                        currentDestination = AppDestination.StagedNotesList
                    }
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
                    onBackClick = {
                        currentDestination = AppDestination.Settings
                    }
                )
            }
        }
    }
}
