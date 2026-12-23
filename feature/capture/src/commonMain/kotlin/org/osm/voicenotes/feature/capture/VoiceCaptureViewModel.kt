package org.osm.voicenotes.feature.capture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.VoiceNote
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.CapturePermissionController
import org.osm.voicenotes.core.platform.CapturePermissionStatus

/**
 * UI state for the hands-free Field Capture Overlay (`VoiceCaptureOverlayScreen`).
 */
data class VoiceCaptureUiState(
    val isCapturing: Boolean = false,
    val statusHeadline: String = "Ready to capture OpenStreetMap Voice Note",
    val liveTranscription: String = "",
    val audioAmplitude: Float = 0.1f,
    val lockedLocation: GeoLocation? = null,
    val stagedNote: VoiceNote? = null,
    val errorMessage: String? = null,
    /** Length of the recording so far. */
    val elapsedMillis: Long = 0L,
    /** A system permission dialog is open; recording has not started. */
    val isAwaitingPermission: Boolean = false,
    /** Recording has ended and the note is being written; it must not be interrupted. */
    val isSaving: Boolean = false,
    /** Set when recording is impossible because the microphone was denied. */
    val deniedPermissions: CapturePermissionStatus? = null,
    /** Text arrived with the intent and is being saved; there is nothing to stop. */
    val isStagingSuppliedText: Boolean = false
)

/**
 * ViewModel driving the Hybrid Voice Capture workflow for both Assistant pre-transcribed
 * intents and interactive microphone + Speech-to-Text sessions.
 */
class VoiceCaptureViewModel(
    private val captureUseCase: CaptureVoiceNoteUseCase,
    private val permissionController: CapturePermissionController,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _uiState = MutableStateFlow(VoiceCaptureUiState())
    val uiState: StateFlow<VoiceCaptureUiState> = _uiState.asStateFlow()

    private var activeCaptureJob: Job? = null

    /** Increases with every launch or dismissal, so that a superseded session cannot change the UI. */
    private var sessionGeneration = 0

    /**
     * Entry point called when the Record Note icon, Quick Settings Tile, Home Screen Widget,
     * Shortcut, shared text, or the in-app button launches voice capture.
     *
     * @param preTranscribedText Non-null when the intent already carries the note text.
     * @param source The trigger that launched capture.
     */
    fun handleCaptureLaunch(
        preTranscribedText: String?,
        source: CaptureSource
    ) {
        val isInteractive = preTranscribedText.isNullOrBlank()
        val current = _uiState.value
        // A second launch of the recorder (icon, tile) leaves the running recording alone.
        if (isInteractive && (current.isCapturing || current.isAwaitingPermission)) return
        // Supplied text arriving during a recording: save the recording first.
        if (current.isCapturing) finishSpeakingNow()
        // A note that is still being written finishes in the background.
        if (!_uiState.value.isSaving) activeCaptureJob?.cancel()
        val generation = ++sessionGeneration

        if (!isInteractive) {
            requireNotNull(preTranscribedText)
            _uiState.value = VoiceCaptureUiState(
                isCapturing = true,
                statusHeadline = "Locking GPS coordinates for Assistant voice note…",
                liveTranscription = preTranscribedText,
                isStagingSuppliedText = true
            )
            activeCaptureJob = scope.launch {
                val result = captureUseCase.captureAssistantPreTranscribedNote(
                    preTranscribedText = preTranscribedText,
                    captureSource = CaptureSource.ASSISTANT_WITH_TEXT
                )
                if (generation != sessionGeneration) return@launch
                result.fold(
                    onSuccess = { note ->
                        _uiState.value = VoiceCaptureUiState(
                            isCapturing = false,
                            statusHeadline = "Note staged for OpenStreetMap review",
                            liveTranscription = note.editedText,
                            lockedLocation = note.capturedLocation,
                            stagedNote = note
                        )
                    },
                    onFailure = { err ->
                        _uiState.value = VoiceCaptureUiState(
                            isCapturing = false,
                            statusHeadline = "Capture failed",
                            errorMessage = err.message ?: "Unable to stage assistant note"
                        )
                    }
                )
            }
        } else {
            val resolvedSource = if (source == CaptureSource.ASSISTANT_WITH_TEXT) {
                CaptureSource.ASSISTANT_VOICE_FALLBACK
            } else {
                source
            }
            _uiState.value = VoiceCaptureUiState(
                isAwaitingPermission = true,
                statusHeadline = "Checking permissions…"
            )
            activeCaptureJob = scope.launch {
                val permissions = permissionController.requestCapturePermissions()
                if (generation != sessionGeneration) return@launch
                if (!permissions.microphoneGranted) {
                    AppLog.warn("Permissions", "Recording blocked: microphone permission denied")
                    _uiState.value = VoiceCaptureUiState(
                        statusHeadline = "Microphone permission needed",
                        deniedPermissions = permissions
                    )
                    return@launch
                }
                _uiState.value = VoiceCaptureUiState(isCapturing = true, statusHeadline = "Starting…")

                captureUseCase.startInteractiveVoiceCapture(captureSource = resolvedSource)
                    .collect { progress ->
                        if (generation != sessionGeneration) return@collect
                        when (progress) {
                            is CaptureSessionProgress.AcquiringLocationAndListening -> {
                                val headline = if (progress.lockedLocation != null) {
                                    "Location locked. Speak your OpenStreetMap note…"
                                } else {
                                    "Locking GPS & listening… Speak your note"
                                }
                                _uiState.update {
                                    if (it.isSaving) {
                                        it.copy(lockedLocation = progress.lockedLocation)
                                    } else {
                                        it.copy(
                                            isCapturing = true,
                                            statusHeadline = headline,
                                            lockedLocation = progress.lockedLocation,
                                            errorMessage = null
                                        )
                                    }
                                }
                            }

                            is CaptureSessionProgress.Recording -> {
                                _uiState.update {
                                    if (it.isSaving) return@update it
                                    it.copy(
                                        isCapturing = true,
                                        statusHeadline = "Recording…",
                                        elapsedMillis = progress.elapsedMillis,
                                        audioAmplitude = progress.audioLevel,
                                        lockedLocation = progress.lockedLocation ?: it.lockedLocation
                                    )
                                }
                            }

                            is CaptureSessionProgress.LiveTranscriptionUpdate -> {
                                _uiState.value = _uiState.value.copy(
                                    isCapturing = true,
                                    statusHeadline = "Recording audio & transcribing…",
                                    liveTranscription = progress.partialText,
                                    audioAmplitude = progress.audioAmplitude,
                                    lockedLocation = progress.lockedLocation ?: _uiState.value.lockedLocation
                                )
                            }

                            is CaptureSessionProgress.NoteStaged -> {
                                _uiState.value = VoiceCaptureUiState(
                                    isCapturing = false,
                                    statusHeadline = "Note staged! Audio & coordinates saved.",
                                    liveTranscription = progress.stagedNote.editedText,
                                    audioAmplitude = 0f,
                                    lockedLocation = progress.stagedNote.capturedLocation,
                                    stagedNote = progress.stagedNote,
                                    errorMessage = null
                                )
                            }

                            is CaptureSessionProgress.CaptureAborted -> {
                                _uiState.value = VoiceCaptureUiState(
                                    isCapturing = false,
                                    statusHeadline = "Could not capture note",
                                    errorMessage = progress.reason
                                )
                            }
                        }
                    }
            }
        }
    }

    /**
     * Stops microphone listening and finalizes the current capture session.
     */
    fun finishSpeakingNow() {
        if (!_uiState.value.isCapturing) return
        _uiState.update { it.copy(isCapturing = false, isSaving = true, statusHeadline = "Saving note…") }
        scope.launch {
            captureUseCase.stopInteractiveCapture()
        }
    }

    /** Looks up the position while nothing is recording, so the GPS state shows before the start. */
    fun refreshIdleLocation() {
        val current = _uiState.value
        val isIdle = !current.isCapturing && !current.isSaving && !current.isAwaitingPermission &&
            current.stagedNote == null
        if (!isIdle || !permissionController.status.value.locationGranted) return
        val generation = sessionGeneration
        scope.launch {
            val location = captureUseCase.currentLocation() ?: return@launch
            if (generation == sessionGeneration) _uiState.update { it.copy(lockedLocation = location) }
        }
    }

    /** Recording in the background is not supported: leaving the screen stops and saves. */
    fun onCaptureScreenHidden() {
        finishSpeakingNow()
    }

    /** Sends the user to the system settings to grant a denied permission. */
    fun openPermissionSettings() {
        permissionController.openAppPermissionSettings()
    }

    /**
     * Closes the capture UI. A recording in progress is cancelled and its audio deleted;
     * a note that is already being saved is kept.
     */
    fun dismissOverlay() {
        val dismissed = _uiState.value
        val job = activeCaptureJob
        sessionGeneration++
        _uiState.value = VoiceCaptureUiState()
        when {
            dismissed.isSaving -> Unit
            dismissed.isCapturing -> scope.launch {
                // The engine deletes the file first; cancelling the job alone would keep it.
                captureUseCase.cancelInteractiveCapture()
                job?.cancel()
            }

            else -> job?.cancel()
        }
    }
}
