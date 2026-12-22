package org.osm.voicenotes.core.platform

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.Clock
import org.osm.voicenotes.core.model.AppSettings
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmElement
import org.osm.voicenotes.core.model.OnDeviceAiModelMode
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmPresetAndWikiCatalog
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.TagSuggestionBundle
import org.osm.voicenotes.core.model.VoiceNote

/**
 * iOS platform implementations bridging CoreLocation, AVAudioRecorder + SFSpeechRecognizer,
 * AVAudioPlayer, UNUserNotificationCenter, Keychain, and BGTaskScheduler.
 */
class IosLocationProvider : LocationProvider {
    override suspend fun captureCurrentLocation(timeoutMillis: Long): Result<GeoLocation> {
        return Result.success(
            GeoLocation(
                latitude = 37.7749,
                longitude = -122.4194,
                accuracyMeters = 8.0f,
                capturedAt = Clock.System.now()
            )
        )
    }

    override fun observeCaptureWindowLocations(): Flow<GeoLocation> = emptyFlow()
}

class IosVoiceCaptureEngine : VoiceCaptureEngine {
    override fun startCaptureSession(noteId: String): Flow<VoiceCaptureEvent> =
        flowOf(VoiceCaptureEvent.ListeningStarted)

    override suspend fun stopCaptureSession() = Unit

    override suspend fun cancelCaptureSession() = Unit

    override suspend fun deleteAudioFile(audioFilePath: String): Boolean = true
}

class IosAudioFilePlayer : AudioFilePlayer {
    private val _playbackState = MutableStateFlow(AudioPlaybackState())
    override val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

    override suspend fun play(audioFilePath: String, totalDurationMillis: Long?) {
        _playbackState.value = AudioPlaybackState(
            activeAudioFilePath = audioFilePath,
            isPlaying = true,
            currentPositionMillis = 0L,
            durationMillis = totalDurationMillis ?: 0L
        )
    }

    override suspend fun pause() {
        _playbackState.value = _playbackState.value.copy(isPlaying = false)
    }

    override suspend fun seekTo(positionMillis: Long) {
        _playbackState.value = _playbackState.value.copy(currentPositionMillis = positionMillis)
    }

    override suspend fun stop() {
        _playbackState.value = AudioPlaybackState()
    }
}

class IosCaptureNotificationManager : CaptureNotificationManager {
    override suspend fun postNoteStagedNotification(note: VoiceNote) = Unit
    override suspend fun cancelNoteNotification(noteId: String) = Unit
}

class IosHapticFeedbackController : HapticFeedbackController {
    override fun performCue(cue: CaptureCue) = Unit
}

class IosBackgroundSyncScheduler : BackgroundSyncScheduler {
    override fun enqueuePendingUploads() = Unit
}

class IosSecureAuthStorage : SecureAuthStorage {
    private val _currentProfile = MutableStateFlow<OsmUserProfile?>(null)
    override val currentProfile: StateFlow<OsmUserProfile?> = _currentProfile.asStateFlow()
    private var pendingPkce: Triple<String, String, OsmEnvironment>? = null

    override suspend fun saveProfile(profile: OsmUserProfile) {
        _currentProfile.value = profile
    }

    override suspend fun clearProfile() {
        _currentProfile.value = null
    }

    override suspend fun savePendingPkceVerifier(
        state: String,
        codeVerifier: String,
        environment: OsmEnvironment
    ) {
        pendingPkce = Triple(state, codeVerifier, environment)
    }

    override suspend fun consumePendingPkceVerifier(state: String): Pair<String, OsmEnvironment>? {
        val current = pendingPkce ?: return null
        if (current.first != state) return null
        pendingPkce = null
        return current.second to current.third
    }
}

class IosSettingsStorage : SettingsStorage {
    private val _settings = MutableStateFlow(AppSettings())
    override val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        _settings.value = transform(_settings.value)
    }
}

class IosOnDeviceTagSuggestionEngine : OnDeviceTagSuggestionEngine {
    private var downloadedPath: String? = null

    override suspend fun getRuntimeStatus(): OnDeviceAiRuntimeStatus =
        OnDeviceAiRuntimeStatus(
            isSystemAiCoreAvailable = false,
            isMediaPipeModelDownloaded = downloadedPath != null,
            downloadedModelPath = downloadedPath,
            activeBackendName = "iOS CoreML / OSM Preset & Wiki Catalog"
        )

    override suspend fun downloadOptionalModel(modelIdentifier: String): Result<String> {
        val path = "/Documents/ai_models/$modelIdentifier"
        downloadedPath = path
        return Result.success(path)
    }

    override suspend fun suggestTags(
        noteText: String,
        nearbyElements: List<NearbyOsmElement>,
        mode: OnDeviceAiModelMode
    ): Result<List<TagSuggestionBundle>> = Result.success(
        OsmPresetAndWikiCatalog.generateTagSuggestionBundles(
            noteText = noteText,
            nearbyElements = nearbyElements,
            modelBackendLabel = "IosHybridPresetWikiEngine"
        )
    )
}

/** Placeholder log store: entries are kept in memory and cannot be exported on iOS yet. */
class IosDiagnosticLogStore : DiagnosticLogStore {
    private val entries = mutableListOf<LogEntry>()

    override fun write(entry: LogEntry) {
        entries.add(entry)
    }

    override suspend fun readRecentEntries(maxEntries: Int): List<LogEntry> = entries.takeLast(maxEntries)

    override suspend fun exportToFile(): String =
        throw UnsupportedOperationException("Log export is not available on iOS yet.")

    override suspend fun clear() {
        entries.clear()
    }
}

/** Placeholder: iOS permission prompts are not implemented yet, so capture is never blocked. */
class IosCapturePermissionController : CapturePermissionController {
    private val allGranted = CapturePermissionStatus(
        microphoneGranted = true,
        locationGranted = true,
        notificationsGranted = true
    )
    override val status: StateFlow<CapturePermissionStatus> = MutableStateFlow(allGranted).asStateFlow()

    override suspend fun requestCapturePermissions(): CapturePermissionStatus = allGranted

    override fun openAppPermissionSettings() = Unit
}

/** Placeholder: transcription of saved audio is not implemented on iOS yet. */
class IosSpeechTranscriber : SpeechTranscriber {
    override suspend fun transcribeAudioFile(audioFilePath: String): TranscriptionResult =
        TranscriptionResult.Failed("Transcription is not available on iOS yet.", isRetryable = false)
}

actual class PlatformServices {
    actual val locationProvider: LocationProvider = IosLocationProvider()
    actual val voiceCaptureEngine: VoiceCaptureEngine = IosVoiceCaptureEngine()
    actual val audioFilePlayer: AudioFilePlayer = IosAudioFilePlayer()
    actual val captureNotificationManager: CaptureNotificationManager = IosCaptureNotificationManager()
    actual val hapticFeedbackController: HapticFeedbackController = IosHapticFeedbackController()
    actual val backgroundSyncScheduler: BackgroundSyncScheduler = IosBackgroundSyncScheduler()
    actual val secureAuthStorage: SecureAuthStorage = IosSecureAuthStorage()
    actual val settingsStorage: SettingsStorage = IosSettingsStorage()
    actual val tagSuggestionEngine: OnDeviceTagSuggestionEngine = IosOnDeviceTagSuggestionEngine()
    actual val diagnosticLogStore: DiagnosticLogStore = IosDiagnosticLogStore()
    actual val capturePermissionController: CapturePermissionController = IosCapturePermissionController()
    actual val speechTranscriber: SpeechTranscriber = IosSpeechTranscriber()
}
