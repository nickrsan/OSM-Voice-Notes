package org.osm.voicenotes.feature.settings

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.platform.LogEntry
import org.osm.voicenotes.core.platform.LogLevel
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import org.osm.voicenotes.core.testing.RecordingDiagnosticLogStore
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DiagnosticsViewModelTest {

    private fun entry(message: String) = LogEntry(
        timestamp = Instant.parse("2026-12-22T22:20:00Z"),
        level = LogLevel.INFO,
        tag = "Test",
        message = message
    )

    @Test
    fun showsNewestEntriesFirst() = runTest {
        val store = RecordingDiagnosticLogStore().apply {
            write(entry("older"))
            write(entry("newer"))
        }
        val viewModel = DiagnosticsViewModel(store, TestScope(StandardTestDispatcher(testScheduler)))

        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(listOf("newer", "older"), viewModel.uiState.value.entries.map { it.message })
    }

    @Test
    fun shareAndSaveProduceAPendingExportUntilConsumed() = runTest {
        val store = RecordingDiagnosticLogStore()
        val viewModel = DiagnosticsViewModel(store, TestScope(StandardTestDispatcher(testScheduler)))

        viewModel.shareLog()
        advanceUntilIdle()
        assertEquals(
            PendingLogExport(store.exportPath, LogExportAction.SHARE),
            viewModel.uiState.value.pendingExport
        )

        viewModel.consumePendingExport()
        assertNull(viewModel.uiState.value.pendingExport)

        viewModel.saveLog()
        advanceUntilIdle()
        assertEquals(LogExportAction.SAVE, viewModel.uiState.value.pendingExport?.action)
    }

    @Test
    fun reportsAFailedExport() = runTest {
        val store = RecordingDiagnosticLogStore().apply {
            exportFailure = IllegalStateException("no space left")
        }
        val viewModel = DiagnosticsViewModel(store, TestScope(StandardTestDispatcher(testScheduler)))

        viewModel.shareLog()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingExport)
        assertContains(assertNotNull(viewModel.uiState.value.errorMessage), "no space left")
    }

    @Test
    fun clearingEmptiesTheStoreAndTheScreen() = runTest {
        val store = RecordingDiagnosticLogStore().apply { write(entry("something")) }
        val viewModel = DiagnosticsViewModel(store, TestScope(StandardTestDispatcher(testScheduler)))

        viewModel.refresh()
        advanceUntilIdle()
        viewModel.clearLog()
        advanceUntilIdle()

        assertTrue(store.entries.isEmpty())
        assertTrue(viewModel.uiState.value.entries.isEmpty())
    }

    @Test
    fun recordingPreferencesHaveDefaultsAndTheTimeoutStaysInRange() = runTest {
        val storage = FakeSettingsStorage()
        val viewModel = SettingsViewModel(
            settingsStorage = storage,
            scope = TestScope(StandardTestDispatcher(testScheduler))
        )
        assertTrue(viewModel.settings.value.autoStopOnSilenceEnabled)
        assertTrue(viewModel.settings.value.captureSoundCuesEnabled)
        assertEquals(4, viewModel.settings.value.silenceTimeoutSeconds)

        viewModel.setAutoStopOnSilenceEnabled(false)
        viewModel.setCaptureSoundCuesEnabled(false)
        viewModel.setSilenceTimeoutSeconds(30)
        advanceUntilIdle()
        assertFalse(storage.settings.value.autoStopOnSilenceEnabled)
        assertFalse(storage.settings.value.captureSoundCuesEnabled)
        assertEquals(10, storage.settings.value.silenceTimeoutSeconds)

        viewModel.setSilenceTimeoutSeconds(0)
        advanceUntilIdle()
        assertEquals(2, storage.settings.value.silenceTimeoutSeconds)
    }

    @Test
    fun fullDetailIsOffByDefaultAndCanBeSwitchedOn() = runTest {
        val storage = FakeSettingsStorage()
        val viewModel = SettingsViewModel(
            settingsStorage = storage,
            scope = TestScope(StandardTestDispatcher(testScheduler))
        )
        assertFalse(viewModel.settings.value.diagnosticFullDetailEnabled)

        viewModel.setDiagnosticFullDetailEnabled(true)
        advanceUntilIdle()

        assertTrue(storage.settings.value.diagnosticFullDetailEnabled)
    }
}
