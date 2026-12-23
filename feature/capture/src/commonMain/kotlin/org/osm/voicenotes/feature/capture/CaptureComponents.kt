package org.osm.voicenotes.feature.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.ui.GpsConfidenceBadge
import org.osm.voicenotes.core.ui.OsmIcons
import org.osm.voicenotes.core.ui.OsmStatusChip
import org.osm.voicenotes.core.ui.formatElapsedTime

/** Width of the soft ring around the record and stop buttons. */
private val BUTTON_RING = 14.dp

/**
 * The large round record / stop button. The ring is part of the touch target.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CaptureRoundButton(
    icon: ImageVector,
    description: String,
    containerColor: Color,
    contentColor: Color,
    ringColor: Color,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = ringColor,
        modifier = modifier.semantics {
            contentDescription = description
            role = Role.Button
        }
    ) {
        Box(modifier = Modifier.padding(BUTTON_RING)) {
            Surface(shape = CircleShape, color = containerColor, contentColor = contentColor) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(size * 0.45f))
                }
            }
        }
    }
}

/** The red stop button shown while recording. */
@Composable
internal fun StopRecordingButton(
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    CaptureRoundButton(
        icon = OsmIcons.Stop,
        description = "Finish speaking and stage OpenStreetMap voice note",
        containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
        ringColor = MaterialTheme.colorScheme.errorContainer,
        size = size,
        onClick = onClick,
        modifier = modifier
    )
}

/** Elapsed recording time, `m:ss`. */
@Composable
internal fun RecordingTime(elapsedMillis: Long, modifier: Modifier = Modifier) {
    val elapsedText = formatElapsedTime(elapsedMillis)
    Text(
        text = elapsedText,
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.Light,
        modifier = modifier.semantics { contentDescription = "Recording time $elapsedText" }
    )
}

/** Level meter: a row of bars that grow with the microphone amplitude. */
@Composable
internal fun AudioLevelBars(
    amplitude: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.error
) {
    val barMultipliers = listOf(0.4f, 0.75f, 1.0f, 0.85f, 0.5f, 0.9f, 0.6f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(48.dp)
            .semantics { contentDescription = "Microphone active waveform indicator" }
    ) {
        barMultipliers.forEach { factor ->
            val barHeight = (10f + (amplitude.coerceIn(0.05f, 1.0f) * factor * 34f)).dp
            Box(
                modifier = Modifier
                    .width(7.dp)
                    .height(barHeight)
                    .background(color, shape = RoundedCornerShape(4.dp))
            )
        }
    }
}

/** The position status: the accuracy once there is a fix, otherwise that it is being looked for. */
@Composable
internal fun CaptureGpsChip(
    location: GeoLocation?,
    modifier: Modifier = Modifier,
    suffix: String? = null
) {
    if (location != null) {
        GpsConfidenceBadge(location = location, modifier = modifier, suffix = suffix)
    } else {
        OsmStatusChip(
            label = "Waiting for GPS",
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            icon = OsmIcons.Pin,
            modifier = modifier.semantics(mergeDescendants = true) {
                contentDescription = "Acquiring high-accuracy GPS coordinates"
            }
        )
    }
}

/** What ends a recording besides tapping stop. [silenceTimeoutSeconds] is null when switched off. */
internal fun automaticStopHint(silenceTimeoutSeconds: Int?): String =
    if (silenceTimeoutSeconds == null) {
        "Stops by itself after 2 minutes"
    } else {
        "Stops by itself after $silenceTimeoutSeconds s of silence"
    }
