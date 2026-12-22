package org.osm.voicenotes.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.platform.LogEntry
import org.osm.voicenotes.core.platform.LogLevel

/**
 * Shows the recent diagnostic log entries and lets the user share, save or clear them.
 */
@Composable
fun DiagnosticsScreen(
    state: DiagnosticsUiState,
    isFullDetailEnabled: Boolean,
    onToggleFullDetail: (Boolean) -> Unit,
    onShareClick: () -> Unit,
    onSaveClick: () -> Unit,
    onClearClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(16.dp)
        ) {
            Text(
                text = "Diagnostics",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Log full detail",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Off: note text is shown as a length and locations are rounded to about 100 m. " +
                            "On: full text and exact coordinates are recorded from now on. " +
                            "Sign-in tokens are never recorded.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(
                    checked = isFullDetailEnabled,
                    onCheckedChange = onToggleFullDetail,
                    modifier = Modifier.semantics {
                        contentDescription = "Toggle full detail in the diagnostic log"
                    }
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onShareClick,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics { contentDescription = "Share log" }
                ) {
                    Text("Share log")
                }
                OutlinedButton(
                    onClick = onSaveClick,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics { contentDescription = "Save log to a file" }
                ) {
                    Text("Save")
                }
                OutlinedButton(
                    onClick = onClearClick,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics { contentDescription = "Clear log" }
                ) {
                    Text("Clear log")
                }
            }

            state.errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (state.entries.isEmpty()) {
                    item {
                        Text(
                            text = "The log is empty.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                items(state.entries) { entry -> LogEntryRow(entry) }
            }

            OutlinedButton(
                onClick = onBackClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { contentDescription = "Back to settings" }
            ) {
                Text("Back to Settings")
            }
        }
    }
}

@Composable
private fun LogEntryRow(entry: LogEntry) {
    // Stack traces are long; the screen shows the start and the exported file has the rest.
    Text(
        text = entry.toLogLine(),
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        maxLines = 8,
        color = if (entry.level == LogLevel.ERROR || entry.level == LogLevel.WARN) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    )
}
