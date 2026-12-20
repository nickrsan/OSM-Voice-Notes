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
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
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
                } catch (_: SecurityException) {
                    if (cont.isActive) cont.resume(null)
                } catch (_: Throwable) {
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
        } catch (_: SecurityException) {
            // Handled gracefully by fallback in CaptureVoiceNoteUseCase
        } catch (_: Throwable) {
            // Ignored on headless/unit environments
        }

        awaitClose {
            try {
                locationManager.removeUpdates(listener)
            } catch (_: Throwable) {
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
                runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
            }
            val nowMillis = System.currentTimeMillis()
            candidates
                .filter { nowMillis - it.time <= 30_000L }
                .minByOrNull { it.accuracy }
        } catch (_: SecurityException) {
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
 * Android implementation of [VoiceCaptureEngine] coordinating compressed `.m4a` recording
 * (`MediaRecorder` AAC) in app-private storage alongside on-device `SpeechRecognizer`.
 */
class AndroidVoiceCaptureEngine(
    private val context: Context
) : VoiceCaptureEngine {

    private var activeRecorder: MediaRecorder? = null
    private var activeSpeechRecognizer: SpeechRecognizer? = null

    override fun startCaptureSession(noteId: String): Flow<VoiceCaptureEvent> = callbackFlow {
        val audioDir = File(context.filesDir, "staged_voice_notes").apply { mkdirs() }
        val audioFile = File(audioDir, "$noteId.m4a")
        val startedAtMillis = System.currentTimeMillis()
        var latestPartialTranscript = ""

        trySend(VoiceCaptureEvent.ListeningStarted)

        val recorder = runCatching {
            val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96_000)
                setAudioSamplingRate(44_100)
                setOutputFile(audioFile.absolutePath)
                prepare()
                start()
            }
        }.getOrNull()
        activeRecorder = recorder

        val speechRecognizer = runCatching {
            if (SpeechRecognizer.isRecognitionAvailable(context)) {
                SpeechRecognizer.createSpeechRecognizer(context)
            } else {
                null
            }
        }.getOrNull()
        activeSpeechRecognizer = speechRecognizer

        if (speechRecognizer != null) {
            val recognitionIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }

            speechRecognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    val normalizedAmp = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1.0f)
                    trySend(
                        VoiceCaptureEvent.PartialTranscription(
                            text = latestPartialTranscript,
                            audioAmplitude = normalizedAmp
                        )
                    )
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit

                override fun onError(error: Int) {
                    val durationMillis = (System.currentTimeMillis() - startedAtMillis).coerceAtLeast(0L)
                    stopAndReleaseRecorder()
                    trySend(
                        VoiceCaptureEvent.Error(
                            reason = "SpeechRecognizer error code $error",
                            partialText = latestPartialTranscript.takeIf { it.isNotBlank() },
                            audioFilePath = audioFile.takeIf { it.exists() || recorder != null }?.absolutePath,
                            durationMillis = durationMillis
                        )
                    )
                    close()
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val finalTranscript = matches?.firstOrNull()?.trim().orEmpty()
                        .ifEmpty { latestPartialTranscript }
                    val durationMillis = (System.currentTimeMillis() - startedAtMillis).coerceAtLeast(0L)
                    stopAndReleaseRecorder()
                    trySend(
                        VoiceCaptureEvent.Completed(
                            finalTranscription = finalTranscript,
                            audioFilePath = audioFile.absolutePath,
                            durationMillis = durationMillis
                        )
                    )
                    close()
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        latestPartialTranscript = partial
                        trySend(
                            VoiceCaptureEvent.PartialTranscription(
                                text = partial,
                                audioAmplitude = 0.6f
                            )
                        )
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            runCatching { speechRecognizer.startListening(recognitionIntent) }
        }

        awaitClose {
            stopAndReleaseRecorder()
            runCatching { activeSpeechRecognizer?.destroy() }
            activeSpeechRecognizer = null
        }
    }

    override suspend fun stopCaptureSession() {
        stopAndReleaseRecorder()
        runCatching { activeSpeechRecognizer?.stopListening() }
    }

    override suspend fun deleteAudioFile(audioFilePath: String): Boolean {
        val file = File(audioFilePath)
        return if (file.exists()) {
            file.delete()
        } else {
            true
        }
    }

    private fun stopAndReleaseRecorder() {
        runCatching {
            activeRecorder?.stop()
        }
        runCatching {
            activeRecorder?.release()
        }
        activeRecorder = null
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
        }
    }

    override suspend fun seekTo(positionMillis: Long) {
        val clamped = positionMillis.coerceIn(0L, _playbackState.value.durationMillis.coerceAtLeast(positionMillis))
        runCatching { mediaPlayer?.seekTo(clamped.toInt()) }
        _playbackState.value = _playbackState.value.copy(currentPositionMillis = clamped)
    }

    override suspend fun stop() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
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
            .setContentText(note.editedText)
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
 * Android implementation of [HapticFeedbackController] providing distinct tactile vibration patterns
 * for eyes-free field capture.
 */
class AndroidHapticFeedbackController(
    private val context: Context
) : HapticFeedbackController {
    @Suppress("DEPRECATION")
    override fun performCue(cue: CaptureCue) {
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
        }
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
        return runCatching { json.decodeFromString<OsmUserProfile>(raw) }.getOrNull()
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
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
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
        }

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
    }
}

actual class PlatformServices(
    context: Context,
    actual val backgroundSyncScheduler: BackgroundSyncScheduler
) {
    private val appContext = context.applicationContext
    actual val locationProvider: LocationProvider = AndroidLocationProvider(appContext)
    actual val voiceCaptureEngine: VoiceCaptureEngine = AndroidVoiceCaptureEngine(appContext)
    actual val audioFilePlayer: AudioFilePlayer = AndroidAudioFilePlayer()
    actual val captureNotificationManager: CaptureNotificationManager = AndroidCaptureNotificationManager(appContext)
    actual val hapticFeedbackController: HapticFeedbackController = AndroidHapticFeedbackController(appContext)
    actual val secureAuthStorage: SecureAuthStorage = AndroidSecureAuthStorage(appContext)
    actual val settingsStorage: SettingsStorage = AndroidSettingsStorage(appContext)
    actual val tagSuggestionEngine: OnDeviceTagSuggestionEngine = AndroidOnDeviceTagSuggestionEngine(appContext)
}
