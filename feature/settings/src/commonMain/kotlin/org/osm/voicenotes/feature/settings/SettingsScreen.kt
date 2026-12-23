package org.osm.voicenotes.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.AppSettings
import org.osm.voicenotes.core.model.OnDeviceAiModelMode
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.ui.OsmIcons
import org.osm.voicenotes.core.ui.OsmScreen
import kotlin.math.roundToInt

/**
 * The Settings tab: a grouped list with the OpenStreetMap account and Sandbox / Production choice,
 * recording behaviour, map and on-device tag suggestion options, and the diagnostic log.
 *
 * @param accountName Display name of the signed-in user, or null when signed out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    accountName: String?,
    onSelectEnvironment: (OsmEnvironment) -> Unit,
    onTogglePostCaptureNotification: (Boolean) -> Unit,
    onUpdateOfflineCacheMegabytes: (Int) -> Unit,
    onToggleRetainAudioAfterUpload: (Boolean) -> Unit,
    onOpenAccountClick: () -> Unit,
    onToggleAiTagSuggestions: (Boolean) -> Unit = {},
    onSelectAiModelMode: (OnDeviceAiModelMode) -> Unit = {},
    onDownloadOptionalAiModel: () -> Unit = {},
    onOpenDiagnosticsClick: () -> Unit = {},
    onToggleAutoStopOnSilence: (Boolean) -> Unit = {},
    onSelectSilenceTimeoutSeconds: (Int) -> Unit = {},
    onToggleCaptureSoundCues: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isMapAndTagsExpanded by rememberSaveable { mutableStateOf(false) }

    OsmScreen(title = "Settings", modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            SectionLabel("Account")
            NavigationRow(
                icon = OsmIcons.User,
                title = "OpenStreetMap account",
                summary = if (accountName != null) "Signed in as $accountName" else "Not signed in",
                description = "Open OpenStreetMap Account and OAuth Login",
                onClick = onOpenAccountClick
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                OsmEnvironment.entries.forEachIndexed { index, environment ->
                    val isProduction = environment == OsmEnvironment.PRODUCTION
                    SegmentedButton(
                        selected = settings.osmEnvironment == environment,
                        onClick = { onSelectEnvironment(environment) },
                        shape = SegmentedButtonDefaults.itemShape(index, OsmEnvironment.entries.size),
                        // Red marks live Production, so that it is never selected unnoticed.
                        colors = if (isProduction) {
                            SegmentedButtonDefaults.colors(
                                activeContainerColor = MaterialTheme.colorScheme.error,
                                activeContentColor = MaterialTheme.colorScheme.onError
                            )
                        } else {
                            SegmentedButtonDefaults.colors()
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .semantics { contentDescription = "Set environment to ${environment.displayName}" }
                    ) {
                        Text(if (isProduction) "Production" else "Sandbox")
                    }
                }
            }

            SectionLabel("Recording")
            SwitchRow(
                title = "Stop on silence",
                summary = if (settings.autoStopOnSilenceEnabled) {
                    "After ${settings.silenceTimeoutSeconds} seconds without speech"
                } else {
                    "Off: a tap or the 2-minute limit ends a note"
                },
                description = "Toggle stopping the recording on silence",
                checked = settings.autoStopOnSilenceEnabled,
                onCheckedChange = onToggleAutoStopOnSilence
            )
            if (settings.autoStopOnSilenceEnabled) {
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
            SwitchRow(
                title = "Start and stop tones",
                summary = "A recording is never longer than 2 minutes",
                description = "Toggle recording start and stop tones",
                checked = settings.captureSoundCuesEnabled,
                onCheckedChange = onToggleCaptureSoundCues
            )
            SwitchRow(
                title = "Notify after each note",
                summary = "A silent reminder to review and upload later",
                description = "Toggle post-capture silent notification",
                checked = settings.postCaptureNotificationEnabled,
                onCheckedChange = onTogglePostCaptureNotification
            )
            SwitchRow(
                title = "Keep audio after upload",
                summary = "Off: recordings are deleted once OpenStreetMap accepts the note",
                description = "Toggle retaining local audio files after upload",
                checked = settings.retainAudioAfterUpload,
                onCheckedChange = onToggleRetainAudioAfterUpload
            )

            SectionLabel("More")
            NavigationRow(
                icon = OsmIcons.Pin,
                title = "Map and tag suggestions",
                summary = null,
                description = if (isMapAndTagsExpanded) {
                    "Hide map and tag suggestion settings"
                } else {
                    "Show map and tag suggestion settings"
                },
                trailingIcon = if (isMapAndTagsExpanded) OsmIcons.ChevronDown else OsmIcons.ChevronRight,
                onClick = { isMapAndTagsExpanded = !isMapAndTagsExpanded }
            )
            if (isMapAndTagsExpanded) {
                MapAndTagSettings(
                    settings = settings,
                    onUpdateOfflineCacheMegabytes = onUpdateOfflineCacheMegabytes,
                    onToggleAiTagSuggestions = onToggleAiTagSuggestions,
                    onSelectAiModelMode = onSelectAiModelMode,
                    onDownloadOptionalAiModel = onDownloadOptionalAiModel
                )
            }
            NavigationRow(
                icon = OsmIcons.Document,
                title = "Diagnostics",
                summary = "View and export the error log",
                description = "Open diagnostics log",
                onClick = onOpenDiagnosticsClick
            )
        }
    }
}

/** Offline tile cache size and the opt-in on-device tag suggestions. */
@Composable
private fun MapAndTagSettings(
    settings: AppSettings,
    onUpdateOfflineCacheMegabytes: (Int) -> Unit,
    onToggleAiTagSuggestions: (Boolean) -> Unit,
    onSelectAiModelMode: (OnDeviceAiModelMode) -> Unit,
    onDownloadOptionalAiModel: () -> Unit
) {
    Column(modifier = Modifier.padding(start = 8.dp)) {
        Text(
            text = "Offline map tile cache limit: ${settings.offlineTileCacheMaxMegabytes} MB",
            style = MaterialTheme.typography.bodyLarge
        )
        Slider(
            value = settings.offlineTileCacheMaxMegabytes.toFloat(),
            onValueChange = { onUpdateOfflineCacheMegabytes(it.toInt()) },
            valueRange = 50f..1000f,
            modifier = Modifier.semantics {
                contentDescription = "Offline map tile cache limit in megabytes"
            }
        )

        SwitchRow(
            title = "On-device AI tag suggestions",
            summary = "Suggests OpenStreetMap key=value tags, with wiki guidance, when you review a note",
            description = "Toggle on-device AI OpenStreetMap tag suggestions",
            checked = settings.aiTagSuggestionsEnabled,
            onCheckedChange = onToggleAiTagSuggestions
        )

        if (settings.aiTagSuggestionsEnabled) {
            OnDeviceAiModelMode.entries.forEach { mode ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .selectable(
                            selected = settings.onDeviceAiModelMode == mode,
                            role = Role.RadioButton,
                            onClick = { onSelectAiModelMode(mode) }
                        )
                        .semantics { contentDescription = "Select on-device AI mode ${mode.displayName}" }
                ) {
                    RadioButton(selected = settings.onDeviceAiModelMode == mode, onClick = null)
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(text = mode.displayName, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = mode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
    )
}

/** A list row that opens something; the whole row is the touch target. */
@Composable
private fun NavigationRow(
    icon: ImageVector,
    title: String,
    summary: String?,
    description: String,
    onClick: () -> Unit,
    trailingIcon: ImageVector = OsmIcons.ChevronRight
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        RowText(title, summary, Modifier.weight(1f))
        Icon(trailingIcon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A labelled switch; tapping anywhere on the row toggles it. */
@Composable
private fun SwitchRow(
    title: String,
    summary: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .semantics { contentDescription = description }
    ) {
        RowText(title, summary, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun RowText(title: String, summary: String?, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(vertical = 6.dp)) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        if (summary != null) {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
