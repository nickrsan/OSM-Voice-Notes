package org.osm.voicenotes.feature.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.osm.voicenotes.core.model.AppSettings
import org.osm.voicenotes.core.model.OnDeviceAiModelMode
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.platform.OnDeviceAiRuntimeStatus
import org.osm.voicenotes.core.platform.OnDeviceTagSuggestionEngine
import org.osm.voicenotes.core.platform.SettingsStorage

/**
 * ViewModel managing user-configurable application settings (`AppSettings`) in `:feature:settings`:
 * - OpenStreetMap target environment (`SANDBOX` vs. `PRODUCTION`)
 * - Post-capture silent notification preference
 * - Offline MapLibre tile cache limit (MB)
 * - Post-upload `.m4a` audio file retention override
 * - Nearby open OSM notes duplicate-check radius (meters)
 * - Opt-in On-Device AI Tagging Suggestions (`aiTagSuggestionsEnabled = false` by default)
 *   and on-device model packaging mode (`OnDeviceAiModelMode`)
 */
class SettingsViewModel(
    private val settingsStorage: SettingsStorage,
    private val tagSuggestionEngine: OnDeviceTagSuggestionEngine? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    val settings: StateFlow<AppSettings> = settingsStorage.settings

    private val _aiRuntimeStatus = MutableStateFlow<OnDeviceAiRuntimeStatus?>(null)
    val aiRuntimeStatus: StateFlow<OnDeviceAiRuntimeStatus?> = _aiRuntimeStatus.asStateFlow()

    init {
        refreshAiRuntimeStatus()
    }

    fun refreshAiRuntimeStatus() {
        val engine = tagSuggestionEngine ?: return
        scope.launch {
            _aiRuntimeStatus.value = engine.getRuntimeStatus()
        }
    }

    fun setOsmEnvironment(environment: OsmEnvironment) {
        scope.launch {
            settingsStorage.updateSettings { it.copy(osmEnvironment = environment) }
        }
    }

    fun setPostCaptureNotificationEnabled(enabled: Boolean) {
        scope.launch {
            settingsStorage.updateSettings { it.copy(postCaptureNotificationEnabled = enabled) }
        }
    }

    fun setOfflineTileCacheMaxMegabytes(maxMegabytes: Int) {
        val clamped = maxMegabytes.coerceIn(50, 2_000)
        scope.launch {
            settingsStorage.updateSettings { it.copy(offlineTileCacheMaxMegabytes = clamped) }
        }
    }

    fun setRetainAudioAfterUpload(retain: Boolean) {
        scope.launch {
            settingsStorage.updateSettings { it.copy(retainAudioAfterUpload = retain) }
        }
    }

    fun setNearbyNotesRadiusMeters(radiusMeters: Double) {
        val clamped = radiusMeters.coerceIn(25.0, 500.0)
        scope.launch {
            settingsStorage.updateSettings { it.copy(nearbyNotesRadiusMeters = clamped) }
        }
    }

    fun setAiTagSuggestionsEnabled(enabled: Boolean) {
        scope.launch {
            settingsStorage.updateSettings { it.copy(aiTagSuggestionsEnabled = enabled) }
            if (enabled) {
                refreshAiRuntimeStatus()
            }
        }
    }

    fun setAutoStopOnSilenceEnabled(enabled: Boolean) {
        scope.launch {
            settingsStorage.updateSettings { it.copy(autoStopOnSilenceEnabled = enabled) }
        }
    }

    fun setSilenceTimeoutSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(
            AppSettings.MIN_SILENCE_TIMEOUT_SECONDS,
            AppSettings.MAX_SILENCE_TIMEOUT_SECONDS
        )
        scope.launch {
            settingsStorage.updateSettings { it.copy(silenceTimeoutSeconds = clamped) }
        }
    }

    fun setCaptureSoundCuesEnabled(enabled: Boolean) {
        scope.launch {
            settingsStorage.updateSettings { it.copy(captureSoundCuesEnabled = enabled) }
        }
    }

    /** Switches the diagnostic log between redacted entries and full note text and coordinates. */
    fun setDiagnosticFullDetailEnabled(enabled: Boolean) {
        scope.launch {
            settingsStorage.updateSettings { it.copy(diagnosticFullDetailEnabled = enabled) }
        }
    }

    fun setOnDeviceAiModelMode(mode: OnDeviceAiModelMode) {
        scope.launch {
            settingsStorage.updateSettings { it.copy(onDeviceAiModelMode = mode) }
        }
    }

    fun downloadOptionalMediaPipeModel(modelIdentifier: String = "gemma-2-2b-it-osm-int4.task") {
        val engine = tagSuggestionEngine ?: return
        scope.launch {
            engine.downloadOptionalModel(modelIdentifier).onSuccess { downloadedPath ->
                settingsStorage.updateSettings {
                    it.copy(
                        downloadedAiModelPath = downloadedPath,
                        onDeviceAiModelMode = OnDeviceAiModelMode.DOWNLOADED_MEDIAPIPE_LLM
                    )
                }
                _aiRuntimeStatus.value = engine.getRuntimeStatus()
            }
        }
    }
}
