package org.osm.voicenotes.feature.settings

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.osm.voicenotes.core.model.OnDeviceAiModelMode
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.testing.FakeOnDeviceTagSuggestionEngine
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @Test
    fun updatesEnvironmentNotificationCacheSizeAndAudioRetentionPreferences() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = FakeSettingsStorage()
        val fakeAiEngine = FakeOnDeviceTagSuggestionEngine()
        val viewModel = SettingsViewModel(
            settingsStorage = storage,
            tagSuggestionEngine = fakeAiEngine,
            scope = TestScope(dispatcher)
        )

        assertEquals(OsmEnvironment.SANDBOX, viewModel.settings.value.osmEnvironment)
        assertTrue(viewModel.settings.value.postCaptureNotificationEnabled)
        assertFalse(viewModel.settings.value.retainAudioAfterUpload)
        // Verify AI Tag Suggestions are disabled by default
        assertFalse(viewModel.settings.value.aiTagSuggestionsEnabled)
        assertEquals(OnDeviceAiModelMode.AUTO_HYBRID, viewModel.settings.value.onDeviceAiModelMode)

        viewModel.setOsmEnvironment(OsmEnvironment.PRODUCTION)
        viewModel.setPostCaptureNotificationEnabled(false)
        viewModel.setOfflineTileCacheMaxMegabytes(500)
        viewModel.setRetainAudioAfterUpload(true)
        viewModel.setNearbyNotesRadiusMeters(200.0)
        viewModel.setAiTagSuggestionsEnabled(true)
        viewModel.setOnDeviceAiModelMode(OnDeviceAiModelMode.PRESET_SCHEMA_ONLY)
        viewModel.downloadOptionalMediaPipeModel("gemma-2-2b-it-osm-int4.task")
        advanceUntilIdle()

        val updated = viewModel.settings.value
        assertEquals(OsmEnvironment.PRODUCTION, updated.osmEnvironment)
        assertFalse(updated.postCaptureNotificationEnabled)
        assertEquals(500, updated.offlineTileCacheMaxMegabytes)
        assertTrue(updated.retainAudioAfterUpload)
        assertEquals(200.0, updated.nearbyNotesRadiusMeters)
        assertTrue(updated.aiTagSuggestionsEnabled)
        assertEquals(OnDeviceAiModelMode.DOWNLOADED_MEDIAPIPE_LLM, updated.onDeviceAiModelMode)
        assertNotNull(updated.downloadedAiModelPath)
        assertEquals(1, fakeAiEngine.downloadInvocations)
    }
}
