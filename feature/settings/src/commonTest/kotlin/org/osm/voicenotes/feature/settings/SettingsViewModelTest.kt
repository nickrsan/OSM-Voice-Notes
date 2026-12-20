package org.osm.voicenotes.feature.settings

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @Test
    fun updatesEnvironmentNotificationCacheSizeAndAudioRetentionPreferences() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = FakeSettingsStorage()
        val viewModel = SettingsViewModel(
            settingsStorage = storage,
            scope = TestScope(dispatcher)
        )

        assertEquals(OsmEnvironment.SANDBOX, viewModel.settings.value.osmEnvironment)
        assertTrue(viewModel.settings.value.postCaptureNotificationEnabled)
        assertFalse(viewModel.settings.value.retainAudioAfterUpload)

        viewModel.setOsmEnvironment(OsmEnvironment.PRODUCTION)
        viewModel.setPostCaptureNotificationEnabled(false)
        viewModel.setOfflineTileCacheMaxMegabytes(500)
        viewModel.setRetainAudioAfterUpload(true)
        viewModel.setNearbyNotesRadiusMeters(200.0)
        advanceUntilIdle()

        val updated = viewModel.settings.value
        assertEquals(OsmEnvironment.PRODUCTION, updated.osmEnvironment)
        assertFalse(updated.postCaptureNotificationEnabled)
        assertEquals(500, updated.offlineTileCacheMaxMegabytes)
        assertTrue(updated.retainAudioAfterUpload)
        assertEquals(200.0, updated.nearbyNotesRadiusMeters)
    }
}
