package org.osm.voicenotes.core.platform

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.osm.voicenotes.core.model.AppSettings
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmElement
import org.osm.voicenotes.core.model.OnDeviceAiModelMode
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.TagSuggestionBundle
import org.osm.voicenotes.core.model.VoiceNote

/**
 * Acquires a fresh high-accuracy GPS fix at the exact start of voice capture
 * and optionally streams improved fixes while the user is speaking.
 */
interface LocationProvider {
    /**
     * Requests a single high-accuracy GPS fix within [timeoutMillis].
     */
    suspend fun captureCurrentLocation(timeoutMillis: Long = 8_000L): Result<GeoLocation>

    /**
     * Streams location fixes during a voice capture window so that if cold-start GPS
     * converges from coarse (e.g., 45m) to fine (e.g., 6m) accuracy while speaking,
     * the capture pipeline retains the highest-accuracy fix from the capture window.
     */
    fun observeCaptureWindowLocations(): Flow<GeoLocation>
}

/**
 * Events emitted by [VoiceCaptureEngine] during an in-app audio + speech recognition session.
 */
sealed interface VoiceCaptureEvent {
    data object ListeningStarted : VoiceCaptureEvent

    /** A microphone level reading, on the 0..1 scale of [normalizeAmplitude]. */
    data class AudioLevel(
        val normalizedLevel: Float,
        val elapsedMillis: Long
    ) : VoiceCaptureEvent

    data class PartialTranscription(
        val text: String,
        val audioAmplitude: Float
    ) : VoiceCaptureEvent

    data class Completed(
        val finalTranscription: String,
        val audioFilePath: String?,
        val durationMillis: Long
    ) : VoiceCaptureEvent

    data class Error(
        val reason: String,
        val partialText: String?,
        val audioFilePath: String?,
        val durationMillis: Long = 0L
    ) : VoiceCaptureEvent
}

/**
 * Records a voice note to an `.m4a` file. The caller decides when the recording ends.
 */
interface VoiceCaptureEngine {
    fun startCaptureSession(noteId: String): Flow<VoiceCaptureEvent>

    /** Finishes the file and emits [VoiceCaptureEvent.Completed] on the session flow. */
    suspend fun stopCaptureSession()

    /** Stops recording and deletes the partial file. No completion event is emitted. */
    suspend fun cancelCaptureSession()

    suspend fun deleteAudioFile(audioFilePath: String): Boolean
}

/** Outcome of turning one recorded file into text. */
sealed interface TranscriptionResult {
    data class Success(val text: String) : TranscriptionResult

    /** The recognizer worked but heard no words. */
    data object NoSpeech : TranscriptionResult

    /** [reason] is shown to the user; [isRetryable] is true when trying again might work. */
    data class Failed(val reason: String, val isRetryable: Boolean) : TranscriptionResult
}

/** Transcribes a saved recording. Implementations must not create further copies of the audio. */
interface SpeechTranscriber {
    suspend fun transcribeAudioFile(audioFilePath: String): TranscriptionResult
}

/** Queues a staged note whose audio still needs to be turned into text. */
fun interface TranscriptionScheduler {
    fun enqueue(noteId: String)
}

/** Which of the runtime permissions used during capture the user has granted. */
data class CapturePermissionStatus(
    val microphoneGranted: Boolean,
    val locationGranted: Boolean,
    val notificationsGranted: Boolean
)

/** Asks for the runtime permissions that capture needs. */
interface CapturePermissionController {
    val status: StateFlow<CapturePermissionStatus>

    /** Shows the system dialogs for anything still missing and returns the outcome. */
    suspend fun requestCapturePermissions(): CapturePermissionStatus

    /** Opens the system settings page where denied permissions can be granted. */
    fun openAppPermissionSettings()
}

/**
 * Playback state exposed to the review screen's `AudioPlayerBar`.
 */
data class AudioPlaybackState(
    val activeAudioFilePath: String? = null,
    val isPlaying: Boolean = false,
    val currentPositionMillis: Long = 0L,
    val durationMillis: Long = 0L,
    val errorMessage: String? = null
) {
    val progressFraction: Float
        get() = if (durationMillis > 0L) {
            (currentPositionMillis.toFloat() / durationMillis.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

/**
 * Plays staged `.m4a` voice note recordings in the review detail screen.
 */
interface AudioFilePlayer {
    val playbackState: StateFlow<AudioPlaybackState>
    suspend fun play(audioFilePath: String, totalDurationMillis: Long? = null)
    suspend fun pause()
    suspend fun seekTo(positionMillis: Long)
    suspend fun stop()
}

/**
 * Posts optional silent post-capture notifications with deep-link actions to Review or Discard
 * a newly staged voice note.
 */
interface CaptureNotificationManager {
    suspend fun postNoteStagedNotification(note: VoiceNote)
    suspend fun cancelNoteNotification(noteId: String)
}

/**
 * Distinct haptic/audio feedback cues for eyes-free Field Capture Mode.
 */
enum class CaptureCue {
    RECORDING_STARTED,
    LOCATION_LOCKED,
    NOTE_STAGED,
    CAPTURE_ERROR
}

interface HapticFeedbackController {
    fun performCue(cue: CaptureCue)
}

/**
 * Schedules background upload of approved (`QUEUED_FOR_UPLOAD`) notes when network connectivity is available.
 */
fun interface BackgroundSyncScheduler {
    fun enqueuePendingUploads()
}

/**
 * Encrypted storage for OpenStreetMap OAuth 2.0 PKCE credentials and active user profile.
 */
interface SecureAuthStorage {
    val currentProfile: StateFlow<OsmUserProfile?>
    suspend fun saveProfile(profile: OsmUserProfile)
    suspend fun clearProfile()
    suspend fun savePendingPkceVerifier(state: String, codeVerifier: String, environment: OsmEnvironment)
    suspend fun consumePendingPkceVerifier(state: String): Pair<String, OsmEnvironment>?
}

/**
 * Persistent storage for user-configurable [AppSettings].
 */
interface SettingsStorage {
    val settings: StateFlow<AppSettings>
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings)
}

/**
 * Runtime status of the on-device AI tag suggestion engine (Android AICore / Gemini Nano,
 * optional downloadable MediaPipe `.task` model, and bundled OSM Preset & Wiki Catalog).
 */
data class OnDeviceAiRuntimeStatus(
    val isSystemAiCoreAvailable: Boolean,
    val isMediaPipeModelDownloaded: Boolean,
    val downloadedModelPath: String? = null,
    val activeBackendName: String
)

/**
 * Generates OpenStreetMap `key=value` tag suggestions and `wiki.openstreetmap.org` guidance
 * from natural-language voice notes 100% on-device.
 */
interface OnDeviceTagSuggestionEngine {
    suspend fun getRuntimeStatus(): OnDeviceAiRuntimeStatus

    /**
     * Optional hook allowing users in Settings to download/prepare a local quantized
     * MediaPipe `.task` model file for devices without system-managed AICore / Gemini Nano.
     */
    suspend fun downloadOptionalModel(modelIdentifier: String = "gemma-2-2b-it-osm-int4.task"): Result<String>

    suspend fun suggestTags(
        noteText: String,
        nearbyElements: List<NearbyOsmElement> = emptyList(),
        mode: OnDeviceAiModelMode = OnDeviceAiModelMode.AUTO_HYBRID
    ): Result<List<TagSuggestionBundle>>
}
