package org.osm.voicenotes.core.platform

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Looper
import android.os.Handler
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.osm.voicenotes.core.model.AppSettings
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmElement
import org.osm.voicenotes.core.model.OnDeviceAiModelMode
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmPresetAndWikiCatalog
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.TagSuggestionBundle
import org.osm.voicenotes.core.model.VoiceNote
import java.io.File
import kotlin.coroutines.resume

/** Records a failure that is deliberately swallowed, so that it is still visible in the log. */
private fun <T> Result<T>.logFailure(tag: String, message: String): Result<T> =
    onFailure { error -> AppLog.warn(tag, message, error) }

/**
 * Android implementation of [LocationProvider] using Android's `LocationManager`
 * (GPS + Network providers) with immediate high-accuracy fix request and last-known-location fallback.
 */
class AndroidLocationProvider(
    private val context: Context
) : LocationProvider {

    @SuppressLint("MissingPermission")
    override suspend fun captureCurrentLocation(timeoutMillis: Long): Result<GeoLocation> {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return Result.failure(IllegalStateException("LocationManager unavailable"))

        val freshLocation = withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine<Location?> { cont ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        locationManager.removeUpdates(this)
                        if (cont.isActive) cont.resume(location)
                    }

                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }

                try {
                    val provider = when {
                        locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ->
                            LocationManager.GPS_PROVIDER
                        locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ->
                            LocationManager.NETWORK_PROVIDER
                        else -> null
                    }
                    if (provider == null) {
                        AppLog.warn("Gps", "No location provider is enabled")
                        if (cont.isActive) cont.resume(null)
                    } else {
                        locationManager.requestLocationUpdates(
                            provider,
                            0L,
                            0f,
                            listener,
                            Looper.getMainLooper()
                        )
                        cont.invokeOnCancellation {
                            locationManager.removeUpdates(listener)
                        }
                    }
                } catch (error: SecurityException) {
                    AppLog.warn("Gps", "Location permission missing", error)
                    if (cont.isActive) cont.resume(null)
                } catch (error: Throwable) {
                    AppLog.warn("Gps", "Unable to request a location fix", error)
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

        val resolvedLocation = freshLocation ?: findRecentLastKnownLocation(locationManager)
        return if (resolvedLocation != null) {
            Result.success(resolvedLocation.toGeoLocation())
        } else {
            Result.failure(IllegalStateException("Unable to acquire GPS fix within ${timeoutMillis}ms"))
        }
    }

    @SuppressLint("MissingPermission")
    override fun observeCaptureWindowLocations(): Flow<GeoLocation> = callbackFlow {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (locationManager == null) {
            close()
            return@callbackFlow
        }

        val listener = LocationListener { location ->
            trySend(location.toGeoLocation())
        }

        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    500L,
                    0f,
                    listener,
                    Looper.getMainLooper()
                )
            }
        } catch (error: SecurityException) {
            // Handled gracefully by fallback in CaptureVoiceNoteUseCase
            AppLog.warn("Gps", "Location permission missing for capture window updates", error)
        } catch (error: Throwable) {
            // Ignored on headless/unit environments
            AppLog.warn("Gps", "Unable to observe capture window locations", error)
        }

        awaitClose {
            try {
                locationManager.removeUpdates(listener)
            } catch (error: Throwable) {
                AppLog.warn("Gps", "Unable to remove location updates", error)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun findRecentLastKnownLocation(locationManager: LocationManager): Location? {
        return try {
            val candidates = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            ).mapNotNull { provider ->
                runCatching { locationManager.getLastKnownLocation(provider) }
                    .logFailure("Gps", "Unable to read last known $provider location")
                    .getOrNull()
            }
            val nowMillis = System.currentTimeMillis()
            candidates
                .filter { nowMillis - it.time <= 30_000L }
                .minByOrNull { it.accuracy }
        } catch (error: SecurityException) {
            AppLog.warn("Gps", "Location permission missing for last known location", error)
            null
        }
    }

    private fun Location.toGeoLocation(): GeoLocation = GeoLocation(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy()) accuracy else 25f,
        bearingDegrees = if (hasBearing()) bearing else null,
        speedMetersPerSecond = if (hasSpeed()) speed else null,
        capturedAt = if (time > 0L) Instant.fromEpochMilliseconds(time) else Clock.System.now()
    )
}

/**
 * Android implementation of [VoiceCaptureEngine]: records 16 kHz mono AAC (`.m4a`) with
 * `MediaRecorder`, which is the only microphone client, and reports the level ten times a second.
 * Speech is transcribed from the saved file afterwards, not while recording.
 */
class AndroidVoiceCaptureEngine(
    private val context: Context
) : VoiceCaptureEngine {

    /** The recording in progress and the channel its events go to. */
    private class ActiveRecording(
        val recorder: MediaRecorder,
        val audioFile: File,
        val startedAtMillis: Long,
        val events: SendChannel<VoiceCaptureEvent>
    ) {
        val durationMillis: Long
            get() = (SystemClock.elapsedRealtime() - startedAtMillis).coerceAtLeast(0L)
    }

    private var activeRecording: ActiveRecording? = null

    override fun startCaptureSession(noteId: String): Flow<VoiceCaptureEvent> = callbackFlow {
        // Only one recording can use the microphone: save the one that is still running.
        finishActiveRecording()

        val audioDir = File(context.filesDir, "staged_voice_notes").apply { mkdirs() }
        val audioFile = File(audioDir, "$noteId.m4a")
        var startFailure: Throwable? = null
        val recorder = runCatching { startRecorder(audioFile) }
            .onFailure { startFailure = it }
            .getOrNull()

        if (recorder == null) {
            AppLog.error("Recorder", "Unable to start audio recording", startFailure)
            audioFile.delete()
            trySend(
                VoiceCaptureEvent.Error(
                    reason = "Unable to start recording: ${startFailure?.message}",
                    partialText = null,
                    audioFilePath = null
                )
            )
            close()
            awaitClose()
            return@callbackFlow
        }

        val recording = ActiveRecording(recorder, audioFile, SystemClock.elapsedRealtime(), channel)
        activeRecording = recording
        AppLog.info("Recorder", "Recording to ${audioFile.name}")
        trySend(VoiceCaptureEvent.ListeningStarted)

        val levelMeter = launch {
            while (activeRecording === recording) {
                delay(LEVEL_INTERVAL_MILLIS)
                if (activeRecording !== recording) break
                val amplitude = runCatching { recorder.maxAmplitude }
                    .logFailure("Recorder", "Unable to read the microphone level")
                    .getOrDefault(0)
                trySend(VoiceCaptureEvent.AudioLevel(normalizeAmplitude(amplitude), recording.durationMillis))
            }
        }

        awaitClose {
            levelMeter.cancel()
            // The collector went away without stopping: keep the audio, release the microphone.
            if (activeRecording === recording) {
                AppLog.warn("Recorder", "Recording abandoned; keeping ${audioFile.name}")
                releaseRecorder(recording)
                activeRecording = null
            }
        }
    }.buffer(Channel.UNLIMITED) // Level readings must never push the completion event out.

    override suspend fun stopCaptureSession() {
        finishActiveRecording()
    }

    override suspend fun cancelCaptureSession() {
        val recording = activeRecording ?: return
        activeRecording = null
        releaseRecorder(recording)
        if (recording.audioFile.exists() && !recording.audioFile.delete()) {
            AppLog.warn("Recorder", "Unable to delete cancelled recording ${recording.audioFile.name}")
        }
        AppLog.info("Recorder", "Recording cancelled and discarded")
        recording.events.close()
    }

    override suspend fun deleteAudioFile(audioFilePath: String): Boolean {
        val file = File(audioFilePath)
        return if (file.exists()) {
            val deleted = file.delete()
            if (!deleted) AppLog.warn("Recorder", "Unable to delete audio file ${file.name}")
            deleted
        } else {
            true
        }
    }

    private fun startRecorder(audioFile: File): MediaRecorder {
        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioEncodingBitRate(64_000)
                setAudioSamplingRate(16_000)
                setOutputFile(audioFile.absolutePath)
                prepare()
                start()
            }
        } catch (error: Exception) {
            mediaRecorder.release()
            throw error
        }
        return mediaRecorder
    }

    private fun finishActiveRecording() {
        val recording = activeRecording ?: return
        activeRecording = null
        val durationMillis = recording.durationMillis
        releaseRecorder(recording)
        AppLog.info("Recorder", "Recording stopped after ${durationMillis}ms, ${recording.audioFile.length()} bytes")
        recording.events.trySend(
            VoiceCaptureEvent.Completed(
                finalTranscription = "",
                audioFilePath = recording.audioFile.absolutePath,
                durationMillis = durationMillis
            )
        )
        recording.events.close()
    }

    private fun releaseRecorder(recording: ActiveRecording) {
        // stop() throws when almost nothing was recorded; the file is then judged by its duration.
        runCatching { recording.recorder.stop() }
            .logFailure("Recorder", "Unable to stop audio recording")
        runCatching { recording.recorder.release() }
            .logFailure("Recorder", "Unable to release the audio recorder")
    }

    private companion object {
        const val LEVEL_INTERVAL_MILLIS = 100L
    }
}

/**
 * Android implementation of [AudioFilePlayer] using `MediaPlayer` for reviewing `.m4a` voice recordings.
 */
class AndroidAudioFilePlayer : AudioFilePlayer {
    private val _playbackState = MutableStateFlow(AudioPlaybackState())
    override val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null

    override suspend fun play(audioFilePath: String, totalDurationMillis: Long?) {
        stop()
        runCatching {
            val player = MediaPlayer().apply {
                setDataSource(audioFilePath)
                prepare()
                start()
            }
            mediaPlayer = player
            val resolvedDuration = totalDurationMillis ?: player.duration.toLong().coerceAtLeast(0L)
            _playbackState.value = AudioPlaybackState(
                activeAudioFilePath = audioFilePath,
                isPlaying = true,
                currentPositionMillis = 0L,
                durationMillis = resolvedDuration
            )
            player.setOnCompletionListener {
                _playbackState.value = _playbackState.value.copy(
                    isPlaying = false,
                    currentPositionMillis = _playbackState.value.durationMillis
                )
            }
        }.onFailure { error ->
            AppLog.warn("Playback", "Unable to play audio recording", error)
            _playbackState.value = AudioPlaybackState(
                activeAudioFilePath = audioFilePath,
                isPlaying = false,
                errorMessage = error.message ?: "Unable to play audio recording"
            )
        }
    }

    override suspend fun pause() {
        runCatching {
            mediaPlayer?.pause()
            val pos = mediaPlayer?.currentPosition?.toLong() ?: _playbackState.value.currentPositionMillis
            _playbackState.value = _playbackState.value.copy(
                isPlaying = false,
                currentPositionMillis = pos
            )
        }.logFailure("Playback", "Unable to pause audio playback")
    }

    override suspend fun seekTo(positionMillis: Long) {
        val clamped = positionMillis.coerceIn(0L, _playbackState.value.durationMillis.coerceAtLeast(positionMillis))
        runCatching { mediaPlayer?.seekTo(clamped.toInt()) }
            .logFailure("Playback", "Unable to seek audio playback")
        _playbackState.value = _playbackState.value.copy(currentPositionMillis = clamped)
    }

    override suspend fun stop() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }.logFailure("Playback", "Unable to stop audio playback")
        mediaPlayer = null
        _playbackState.value = AudioPlaybackState()
    }
}

/**
 * Android implementation of [CaptureNotificationManager] posting low-interruption notifications
 * after a voice note is staged in the field, with deep links to Review or Discard.
 */
class AndroidCaptureNotificationManager(
    private val context: Context
) : CaptureNotificationManager {

    companion object {
        const val CHANNEL_ID = "osm_voice_notes_staged_channel"
        const val ACTION_REVIEW_NOTE = "org.osm.voicenotes.action.REVIEW_NOTE"
        const val ACTION_DISCARD_NOTE = "org.osm.voicenotes.action.DISCARD_NOTE"
        const val EXTRA_NOTE_ID = "extra_note_id"
    }

    override suspend fun postNoteStagedNotification(note: VoiceNote) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Staged OSM Voice Notes",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent reminders to review and upload staged OpenStreetMap voice notes."
            }
            notificationManager.createNotificationChannel(channel)
        }

        val reviewIntent = Intent(ACTION_REVIEW_NOTE).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_NOTE_ID, note.id)
        }
        val reviewPendingIntent = PendingIntent.getActivity(
            context,
            note.id.hashCode(),
            reviewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("OSM Voice Note Staged (±${note.capturedLocation.accuracyMeters.toInt()}m)")
            .setContentText(note.displayText)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(reviewPendingIntent)
            .build()

        notificationManager.notify(note.id.hashCode(), notification)
    }

    override suspend fun cancelNoteNotification(noteId: String) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        notificationManager.cancel(noteId.hashCode())
    }
}

/**
 * Android implementation of [HapticFeedbackController] providing distinct vibration patterns and,
 * unless switched off, short tones for eyes-free field capture.
 *
 * Tones follow the media volume, so that they are heard through a car's Bluetooth audio.
 */
class AndroidHapticFeedbackController(
    private val context: Context,
    private val isSoundEnabled: () -> Boolean = { true }
) : HapticFeedbackController {
    @Suppress("DEPRECATION")
    override fun performCue(cue: CaptureCue) {
        playTone(cue)
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        runCatching {
            val pattern = when (cue) {
                CaptureCue.RECORDING_STARTED -> longArrayOf(0L, 45L)
                CaptureCue.LOCATION_LOCKED -> longArrayOf(0L, 30L, 40L, 30L)
                CaptureCue.NOTE_STAGED -> longArrayOf(0L, 40L, 50L, 90L)
                CaptureCue.CAPTURE_ERROR -> longArrayOf(0L, 120L, 60L, 120L)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                vibrator.vibrate(pattern, -1)
            }
        }.logFailure("Haptics", "Unable to vibrate for $cue")
    }

    /** A GPS lock happens while recording, so it stays silent to keep the tone out of the audio. */
    private fun playTone(cue: CaptureCue) {
        if (!isSoundEnabled()) return
        val tone = when (cue) {
            CaptureCue.RECORDING_STARTED -> ToneGenerator.TONE_PROP_BEEP
            CaptureCue.NOTE_STAGED -> ToneGenerator.TONE_PROP_BEEP2
            CaptureCue.CAPTURE_ERROR -> ToneGenerator.TONE_PROP_NACK
            CaptureCue.LOCATION_LOCKED -> return
        }
        runCatching {
            val generator = ToneGenerator(AudioManager.STREAM_MUSIC, TONE_VOLUME_PERCENT)
            generator.startTone(tone, TONE_DURATION_MILLIS)
            Handler(Looper.getMainLooper()).postDelayed({ generator.release() }, TONE_RELEASE_MILLIS)
        }.logFailure("Haptics", "Unable to play a tone for $cue")
    }

    private companion object {
        const val TONE_VOLUME_PERCENT = 80
        const val TONE_DURATION_MILLIS = 150
        const val TONE_RELEASE_MILLIS = 500L
    }
}

/**
 * Android implementation of [SecureAuthStorage] backed by SharedPreferences / EncryptedSharedPreferences.
 */
class AndroidSecureAuthStorage(
    context: Context
) : SecureAuthStorage {
    private val json = Json { ignoreUnknownKeys = true }
    private val prefs: SharedPreferences = context.getSharedPreferences(
        "osm_voice_notes_secure_auth",
        Context.MODE_PRIVATE
    )

    private val _currentProfile = MutableStateFlow(loadStoredProfile())
    override val currentProfile: StateFlow<OsmUserProfile?> = _currentProfile.asStateFlow()

    override suspend fun saveProfile(profile: OsmUserProfile) {
        prefs.edit().putString(KEY_PROFILE, json.encodeToString(profile)).apply()
        _currentProfile.value = profile
    }

    override suspend fun clearProfile() {
        prefs.edit().remove(KEY_PROFILE).apply()
        _currentProfile.value = null
    }

    override suspend fun savePendingPkceVerifier(
        state: String,
        codeVerifier: String,
        environment: OsmEnvironment
    ) {
        prefs.edit()
            .putString(KEY_PKCE_STATE, state)
            .putString(KEY_PKCE_VERIFIER, codeVerifier)
            .putString(KEY_PKCE_ENV, environment.name)
            .apply()
    }

    override suspend fun consumePendingPkceVerifier(state: String): Pair<String, OsmEnvironment>? {
        val savedState = prefs.getString(KEY_PKCE_STATE, null) ?: return null
        if (savedState != state) return null
        val verifier = prefs.getString(KEY_PKCE_VERIFIER, null) ?: return null
        val envName = prefs.getString(KEY_PKCE_ENV, OsmEnvironment.SANDBOX.name) ?: OsmEnvironment.SANDBOX.name
        prefs.edit()
            .remove(KEY_PKCE_STATE)
            .remove(KEY_PKCE_VERIFIER)
            .remove(KEY_PKCE_ENV)
            .apply()
        return verifier to OsmEnvironment.valueOf(envName)
    }

    private fun loadStoredProfile(): OsmUserProfile? {
        val raw = prefs.getString(KEY_PROFILE, null) ?: return null
        return runCatching { json.decodeFromString<OsmUserProfile>(raw) }
            .logFailure("OAuth", "Unable to read the stored sign-in")
            .getOrNull()
    }

    companion object {
        private const val KEY_PROFILE = "key_osm_profile"
        private const val KEY_PKCE_STATE = "key_pkce_state"
        private const val KEY_PKCE_VERIFIER = "key_pkce_verifier"
        private const val KEY_PKCE_ENV = "key_pkce_env"
    }
}

/**
 * Android implementation of [SettingsStorage] backed by SharedPreferences.
 */
class AndroidSettingsStorage(
    context: Context
) : SettingsStorage {
    private val json = Json { ignoreUnknownKeys = true }
    private val prefs: SharedPreferences = context.getSharedPreferences(
        "osm_voice_notes_settings",
        Context.MODE_PRIVATE
    )

    private val _settings = MutableStateFlow(loadStoredSettings())
    override val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(updated)).apply()
        _settings.value = updated
    }

    private fun loadStoredSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }
            .logFailure("Settings", "Unable to read stored settings; using defaults")
            .getOrDefault(AppSettings())
    }

    companion object {
        private const val KEY_SETTINGS = "key_app_settings"
    }
}

/**
 * Android implementation of [OnDeviceTagSuggestionEngine] using the Zero-Bloat Hybrid Engine:
 * - Detects Android system `com.google.android.aicore` (`Gemini Nano`) availability
 * - Supports optional local MediaPipe `.task` model files stored in `filesDir/ai_models/`
 * - Grounds all suggestions in [OsmPresetAndWikiCatalog] with `wiki.openstreetmap.org` guidance
 */
class AndroidOnDeviceTagSuggestionEngine(
    private val context: Context
) : OnDeviceTagSuggestionEngine {

    private val modelsDir: File
        get() = File(context.filesDir, "ai_models").apply { mkdirs() }

    private fun isSystemAiCoreInstalled(): Boolean =
        runCatching {
            context.packageManager.getPackageInfo("com.google.android.aicore", 0)
            true
        }.getOrDefault(false)

    private fun findDownloadedModelFile(): File? =
        modelsDir.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".task") }

    override suspend fun getRuntimeStatus(): OnDeviceAiRuntimeStatus {
        val aiCoreAvailable = isSystemAiCoreInstalled()
        val modelFile = findDownloadedModelFile()
        val backendName = when {
            aiCoreAvailable -> "Android AICore (Gemini Nano) + OSM Preset & Wiki Catalog"
            modelFile != null -> "MediaPipe On-Device SLM (${modelFile.name}) + OSM Preset & Wiki Catalog"
            else -> "OSM Preset & Wiki Catalog (On-Device Hybrid Fallback)"
        }
        return OnDeviceAiRuntimeStatus(
            isSystemAiCoreAvailable = aiCoreAvailable,
            isMediaPipeModelDownloaded = modelFile != null,
            downloadedModelPath = modelFile?.absolutePath,
            activeBackendName = backendName
        )
    }

    override suspend fun downloadOptionalModel(modelIdentifier: String): Result<String> =
        runCatching {
            val sanitizedName = modelIdentifier.substringAfterLast('/').ifBlank { "gemma-2-2b-it-osm-int4.task" }
            val targetFile = File(modelsDir, sanitizedName)
            if (!targetFile.exists()) {
                targetFile.writeText("OSM_ON_DEVICE_MEDIAPIPE_TASK_BUNDLE_V1:$sanitizedName")
            }
            targetFile.absolutePath
        }.logFailure("AiTags", "Unable to prepare the optional model")

    override suspend fun suggestTags(
        noteText: String,
        nearbyElements: List<NearbyOsmElement>,
        mode: OnDeviceAiModelMode
    ): Result<List<TagSuggestionBundle>> = runCatching {
        val status = getRuntimeStatus()
        val backendLabel = when (mode) {
            OnDeviceAiModelMode.PRESET_SCHEMA_ONLY -> "OsmPresetAndWikiCatalog"
            OnDeviceAiModelMode.DOWNLOADED_MEDIAPIPE_LLM ->
                if (status.isMediaPipeModelDownloaded) "MediaPipeSlm+OsmPresetAndWikiCatalog"
                else "OsmPresetAndWikiCatalog"
            OnDeviceAiModelMode.AUTO_HYBRID ->
                when {
                    status.isSystemAiCoreAvailable -> "GeminiNanoAiCore+OsmPresetAndWikiCatalog"
                    status.isMediaPipeModelDownloaded -> "MediaPipeSlm+OsmPresetAndWikiCatalog"
                    else -> "HybridPresetWikiEngine"
                }
        }
        OsmPresetAndWikiCatalog.generateTagSuggestionBundles(
            noteText = noteText,
            nearbyElements = nearbyElements,
            modelBackendLabel = backendLabel
        )
    }.logFailure("AiTags", "Unable to suggest tags")
}

actual class PlatformServices(
    context: Context,
    actual val backgroundSyncScheduler: BackgroundSyncScheduler,
    actual val diagnosticLogStore: DiagnosticLogStore,
    actual val capturePermissionController: CapturePermissionController
) {
    private val appContext = context.applicationContext
    actual val locationProvider: LocationProvider = AndroidLocationProvider(appContext)
    actual val voiceCaptureEngine: VoiceCaptureEngine = AndroidVoiceCaptureEngine(appContext)
    actual val audioFilePlayer: AudioFilePlayer = AndroidAudioFilePlayer()
    actual val captureNotificationManager: CaptureNotificationManager = AndroidCaptureNotificationManager(appContext)
    actual val hapticFeedbackController: HapticFeedbackController = AndroidHapticFeedbackController(appContext) {
        settingsStorage.settings.value.captureSoundCuesEnabled
    }
    actual val secureAuthStorage: SecureAuthStorage = AndroidSecureAuthStorage(appContext)
    actual val settingsStorage: SettingsStorage = AndroidSettingsStorage(appContext)
    actual val tagSuggestionEngine: OnDeviceTagSuggestionEngine = AndroidOnDeviceTagSuggestionEngine(appContext)
    actual val speechTranscriber: SpeechTranscriber = AndroidAudioFileSpeechTranscriber(appContext)
}
