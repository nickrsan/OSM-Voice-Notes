package org.osm.voicenotes.feature.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.osm.voicenotes.core.model.AppSettings
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.platform.SettingsStorage

/**
 * ViewModel managing user-configurable application settings (`AppSettings`) in `:feature:settings`:
 * - OpenStreetMap target environment (`SANDBOX` vs. `PRODUCTION`)
 * - Post-capture silent notification preference
 * - Offline MapLibre tile cache limit (MB)
 * - Post-upload `.m4a` audio file retention override
 * - Nearby open OSM notes duplicate-check radius (meters)
 */
class SettingsViewModel(
    private val settingsStorage: SettingsStorage,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    val settings: StateFlow<AppSettings> = settingsStorage.settings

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
}
