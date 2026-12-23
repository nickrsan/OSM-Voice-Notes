package org.osm.voicenotes.feature.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.DiagnosticLogStore
import org.osm.voicenotes.core.platform.LogEntry

/** What the platform should do with an exported log report. */
enum class LogExportAction { SHARE, SAVE }

/** A report that has been written and is waiting for the platform share sheet or file picker. */
data class PendingLogExport(
    val filePath: String,
    val action: LogExportAction
)

data class DiagnosticsUiState(
    /** Newest first, which is what someone looking for a fresh failure needs. */
    val entries: List<LogEntry> = emptyList(),
    val pendingExport: PendingLogExport? = null,
    val errorMessage: String? = null
)

/**
 * Drives the Diagnostics screen: shows recent log entries, exports them and clears them.
 */
class DiagnosticsViewModel(
    private val logStore: DiagnosticLogStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _uiState = MutableStateFlow(DiagnosticsUiState())
    val uiState: StateFlow<DiagnosticsUiState> = _uiState.asStateFlow()

    /** Reloads the entries shown on screen. */
    fun refresh() {
        scope.launch { reloadEntries() }
    }

    fun shareLog() = export(LogExportAction.SHARE)

    fun saveLog() = export(LogExportAction.SAVE)

    /** Called once the platform has taken over the pending report, so it is not opened twice. */
    fun consumePendingExport() {
        _uiState.update { it.copy(pendingExport = null) }
    }

    fun clearLog() {
        scope.launch {
            runCatching { logStore.clear() }
                .onFailure { error -> showError("Unable to clear the log", error) }
            reloadEntries()
        }
    }

    private fun export(action: LogExportAction) {
        scope.launch {
            runCatching { logStore.exportToFile() }
                .onSuccess { path ->
                    _uiState.update {
                        it.copy(pendingExport = PendingLogExport(path, action), errorMessage = null)
                    }
                }
                .onFailure { error -> showError("Unable to export the log", error) }
        }
    }

    private suspend fun reloadEntries() {
        runCatching { logStore.readRecentEntries() }
            .onSuccess { entries -> _uiState.update { it.copy(entries = entries.asReversed()) } }
            .onFailure { error -> showError("Unable to read the log", error) }
    }

    private fun showError(message: String, error: Throwable) {
        AppLog.warn("Diagnostics", message, error)
        _uiState.update { it.copy(errorMessage = "$message: ${error.message}") }
    }
}
