package org.osm.voicenotes.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.osm.voicenotes.core.platform.LogEntry
import org.osm.voicenotes.core.platform.LogLevel
import org.osm.voicenotes.core.ui.OsmIcons
import org.osm.voicenotes.core.ui.OsmScreen

/**
 * Shows the recent diagnostic log entries and lets the user share, save or clear them.
 *
 * @param deviceSummary App version and device, shown above the log.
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
    modifier: Modifier = Modifier,
    deviceSummary: String = ""
) {
    val listState = rememberLazyListState()
    // The newest entries are the interesting ones.
    LaunchedEffect(state.entries.size) {
        if (state.entries.isNotEmpty()) listState.scrollToItem(state.entries.lastIndex)
    }

    OsmScreen(
        title = "Diagnostics",
        modifier = modifier,
        onBackClick = onBackClick,
        backContentDescription = "Back to settings"
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = listOf(deviceSummary, "${state.entries.size} entries")
                    .filter { it.isNotBlank() }
                    .joinToString(" \u00b7 "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(8.dp)
                ) {
                    if (state.entries.isEmpty()) {
                        item {
                            Text(text = "The log is empty.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    items(state.entries) { entry -> LogEntryRow(entry) }
                }
            }

            state.errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .toggleable(value = isFullDetailEnabled, role = Role.Switch, onValueChange = onToggleFullDetail)
                    .semantics { contentDescription = "Toggle full detail in the diagnostic log" }
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Include note text and exact location",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = "Off: text is logged as a length, location to about 100 m. " +
                            "Sign-in tokens are never recorded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = isFullDetailEnabled, onCheckedChange = null)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onShareClick,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics { contentDescription = "Share log" }
                ) {
                    Icon(OsmIcons.Share, contentDescription = null)
                    Text(text = "Share log", modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedButton(
                    onClick = onSaveClick,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .semantics { contentDescription = "Save log to a file" }
                ) {
                    Text("Save")
                }
            }
            TextButton(
                onClick = onClearClick,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { contentDescription = "Clear log" }
            ) {
                Text("Clear log")
            }
        }
    }
}

@Composable
private fun LogEntryRow(entry: LogEntry) {
    // Stack traces are long; the screen shows the start and the exported file has the rest.
    val time = entry.timestamp.toLocalDateTime(TimeZone.currentSystemDefault()).time
    val clockTime = listOf(time.hour, time.minute, time.second)
        .joinToString(":") { it.toString().padStart(2, '0') }
    Text(
        text = "$clockTime ${entry.level.name.first()} ${entry.tag}: ${entry.message.trimEnd()}",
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
