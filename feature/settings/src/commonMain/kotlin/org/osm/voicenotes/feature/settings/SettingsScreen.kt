package org.osm.voicenotes.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.AppSettings
import org.osm.voicenotes.core.model.OnDeviceAiModelMode
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.ui.OsmEnvironmentBanner
import kotlin.math.roundToInt

/**
 * Accessible Settings screen allowing users to configure OpenStreetMap Sandbox vs. Production,
 * post-capture notifications, offline map tile cache size, nearby note check radius,
 * audio retention after upload, and opt-in On-Device AI Tag Suggestions (`wiki.openstreetmap.org` grounded).
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onSelectEnvironment: (OsmEnvironment) -> Unit,
    onTogglePostCaptureNotification: (Boolean) -> Unit,
    onUpdateOfflineCacheMegabytes: (Int) -> Unit,
    onToggleRetainAudioAfterUpload: (Boolean) -> Unit,
    onToggleAiTagSuggestions: (Boolean) -> Unit = {},
    onSelectAiModelMode: (OnDeviceAiModelMode) -> Unit = {},
    onDownloadOptionalAiModel: () -> Unit = {},
    onOpenDiagnosticsClick: () -> Unit = {},
    onToggleAutoStopOnSilence: (Boolean) -> Unit = {},
    onSelectSilenceTimeoutSeconds: (Int) -> Unit = {},
    onToggleCaptureSoundCues: (Boolean) -> Unit = {},
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        OsmEnvironmentBanner(environment = settings.osmEnvironment)

        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text(
                text = "Settings & Privacy",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )

            // Recording behaviour: when a note ends and whether tones are played
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "Recording",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    RecordingSwitchRow(
                        label = "Stop when I stop speaking",
                        description = "Toggle stopping the recording on silence",
                        checked = settings.autoStopOnSilenceEnabled,
                        onCheckedChange = onToggleAutoStopOnSilence
                    )
                    if (settings.autoStopOnSilenceEnabled) {
                        Text(
                            text = "Stop after ${settings.silenceTimeoutSeconds} seconds of silence",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = settings.silenceTimeoutSeconds.toFloat(),
                            onValueChange = { onSelectSilenceTimeoutSeconds(it.roundToInt()) },
                            valueRange = AppSettings.MIN_SILENCE_TIMEOUT_SECONDS.toFloat()..
                                AppSettings.MAX_SILENCE_TIMEOUT_SECONDS.toFloat(),
                            steps = AppSettings.MAX_SILENCE_TIMEOUT_SECONDS -
                                AppSettings.MIN_SILENCE_TIMEOUT_SECONDS - 1,
                            modifier = Modifier.semantics {
                                contentDescription = "Seconds of silence before the recording stops"
                            }
                        )
                    }
                    RecordingSwitchRow(
                        label = "Tones when recording starts and stops",
                        description = "Toggle recording start and stop tones",
                        checked = settings.captureSoundCuesEnabled,
                        onCheckedChange = onToggleCaptureSoundCues
                    )
                    Text(
                        text = "A recording is never longer than 2 minutes.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // 1. OpenStreetMap Target Environment
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "OpenStreetMap API Environment",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OsmEnvironment.entries.forEach { env ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                        ) {
                            RadioButton(
                                selected = settings.osmEnvironment == env,
                                onClick = { onSelectEnvironment(env) },
                                modifier = Modifier.semantics {
                                    contentDescription = "Set environment to ${env.displayName}"
                                }
                            )
                            Text(
                                text = env.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            }

            // 2. Post-Capture Notification Toggle
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Post-Capture Silent Notification",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Show a silent notification after capturing a voice note so you remember to review and upload later.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = settings.postCaptureNotificationEnabled,
                        onCheckedChange = onTogglePostCaptureNotification,
                        modifier = Modifier.semantics {
                            contentDescription = "Toggle post-capture silent notification"
                        }
                    )
                }
            }

            // 3. Audio Purge vs Retention Override
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Retain Local Audio (.m4a) After Upload",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "When off (default), raw .m4a recordings are automatically deleted from local storage as soon as OpenStreetMap accepts the note.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = settings.retainAudioAfterUpload,
                        onCheckedChange = onToggleRetainAudioAfterUpload,
                        modifier = Modifier.semantics {
                            contentDescription = "Toggle retaining local audio files after upload"
                        }
                    )
                }
            }

            // 4. Offline Map Tile Cache Limit
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "Offline Map Tile Cache Limit: ${settings.offlineTileCacheMaxMegabytes} MB",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Slider(
                        value = settings.offlineTileCacheMaxMegabytes.toFloat(),
                        onValueChange = { onUpdateOfflineCacheMegabytes(it.toInt()) },
                        valueRange = 50f..1000f,
                        modifier = Modifier.semantics {
                            contentDescription = "Offline map tile cache limit in megabytes"
                        }
                    )
                }
            }

            // 5. On-Device AI OpenStreetMap Tagging Suggestions (Opt-In, Disabled by Default)
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "On-Device AI Tag Suggestions (Optional)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Disabled by default. When enabled, the Note Review screen suggests OpenStreetMap key=value tags with wiki.openstreetmap.org guidance and lets you upload tags to a new Point or existing Node/Way/Relation.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Switch(
                            checked = settings.aiTagSuggestionsEnabled,
                            onCheckedChange = onToggleAiTagSuggestions,
                            modifier = Modifier.semantics {
                                contentDescription = "Toggle on-device AI OpenStreetMap tag suggestions"
                            }
                        )
                    }

                    if (settings.aiTagSuggestionsEnabled) {
                        Text(
                            text = "On-Device AI Model Packaging",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        OnDeviceAiModelMode.entries.forEach { mode ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                            ) {
                                RadioButton(
                                    selected = settings.onDeviceAiModelMode == mode,
                                    onClick = { onSelectAiModelMode(mode) },
                                    modifier = Modifier.semantics {
                                        contentDescription = "Select on-device AI mode ${mode.displayName}"
                                    }
                                )
                                Column(modifier = Modifier.padding(start = 8.dp)) {
                                    Text(
                                        text = mode.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = mode.description,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onDownloadOptionalAiModel,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .semantics {
                                    contentDescription = "Download optional local MediaPipe on-device AI model"
                                }
                        ) {
                            Text(
                                if (settings.downloadedAiModelPath != null) {
                                    "On-Device MediaPipe Model Ready (${settings.downloadedAiModelPath})"
                                } else {
                                    "Prepare Optional Local MediaPipe Model (.task)"
                                }
                            )
                        }
                    }
                }
            }

            // 6. Diagnostic log viewer and export
            OutlinedButton(
                onClick = onOpenDiagnosticsClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics {
                        contentDescription = "Open diagnostics log"
                    }
            ) {
                Text("Diagnostics & Log Export")
            }

            OutlinedButton(
                onClick = onBackClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics {
                        contentDescription = "Back to staged notes"
                    }
            ) {
                Text("Back to Staged Notes")
            }
        }
    }
}

/** A labelled switch whose touch target is at least 48 dp high. */
@Composable
private fun RecordingSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = description }
        )
    }
}
