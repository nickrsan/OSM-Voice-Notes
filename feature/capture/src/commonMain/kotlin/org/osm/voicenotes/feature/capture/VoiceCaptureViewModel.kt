package org.osm.voicenotes.feature.capture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.osm.voicenotes.core.model.CaptureSource
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.VoiceNote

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
    val errorMessage: String? = null
)

/**
 * ViewModel driving the Hybrid Voice Capture workflow for both Assistant pre-transcribed
 * intents and interactive microphone + Speech-to-Text sessions.
 */
class VoiceCaptureViewModel(
    private val captureUseCase: CaptureVoiceNoteUseCase,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _uiState = MutableStateFlow(VoiceCaptureUiState())
    val uiState: StateFlow<VoiceCaptureUiState> = _uiState.asStateFlow()

    private var activeCaptureJob: Job? = null

    /**
     * Entry point called when an Android Assistant App Action, Quick Settings Tile,
     * Home Screen Widget, Shortcut, or in-app FAB launches voice capture.
     *
     * @param preTranscribedText Non-null when Google Assistant / Gemini passes the spoken note text directly.
     * @param source The trigger that launched capture.
     */
    fun handleCaptureLaunch(
        preTranscribedText: String?,
        source: CaptureSource
    ) {
        activeCaptureJob?.cancel()
        if (!preTranscribedText.isNullOrBlank()) {
            _uiState.value = VoiceCaptureUiState(
                isCapturing = true,
                statusHeadline = "Locking GPS coordinates for Assistant voice note…",
                liveTranscription = preTranscribedText
            )
            activeCaptureJob = scope.launch {
                val result = captureUseCase.captureAssistantPreTranscribedNote(
                    preTranscribedText = preTranscribedText,
                    captureSource = CaptureSource.ASSISTANT_WITH_TEXT
                )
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
            activeCaptureJob = scope.launch {
                captureUseCase.startInteractiveVoiceCapture(captureSource = resolvedSource)
                    .collect { progress ->
                        when (progress) {
                            is CaptureSessionProgress.AcquiringLocationAndListening -> {
                                val headline = if (progress.lockedLocation != null) {
                                    "Location locked. Speak your OpenStreetMap note…"
                                } else {
                                    "Locking GPS & listening… Speak your note"
                                }
                                _uiState.value = _uiState.value.copy(
                                    isCapturing = true,
                                    statusHeadline = headline,
                                    lockedLocation = progress.lockedLocation,
                                    errorMessage = null
                                )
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
        scope.launch {
            captureUseCase.stopInteractiveCapture()
        }
    }

    /**
     * Cancels an active capture session and resets UI state.
     */
    fun dismissOverlay() {
        activeCaptureJob?.cancel()
        _uiState.value = VoiceCaptureUiState()
    }
}
