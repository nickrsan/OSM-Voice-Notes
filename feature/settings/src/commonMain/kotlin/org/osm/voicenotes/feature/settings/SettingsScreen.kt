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
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.ui.OsmEnvironmentBanner

/**
 * Accessible Settings screen allowing users to configure OpenStreetMap Sandbox vs. Production,
 * post-capture notifications, offline map tile cache size, nearby note check radius,
 * and audio retention after upload.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onSelectEnvironment: (OsmEnvironment) -> Unit,
    onTogglePostCaptureNotification: (Boolean) -> Unit,
    onUpdateOfflineCacheMegabytes: (Int) -> Unit,
    onToggleRetainAudioAfterUpload: (Boolean) -> Unit,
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
