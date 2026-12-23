package org.osm.voicenotes.feature.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.ui.OsmScreen

/**
 * Stands in for driving mode until it is built, so that the Record tab button and the
 * "Driving mode" shortcut lead somewhere that explains itself and has a way back.
 *
 * Driving mode itself is step 7 of `.junie/plans/fix-recording-logs-and-redesign-ui.md`,
 * which replaces this screen.
 */
@Composable
fun DrivingModeComingSoonScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OsmScreen(title = "Driving mode", modifier = modifier, onBackClick = onBackClick) {
        // Scrollable, so that the button stays reachable in landscape or with large text.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(24.dp)
        ) {
            Text(
                text = "Coming soon",
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Driving mode is not available yet. To record hands-free now, say " +
                    "\"Hey Google, open Record Note\".",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onBackClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
                    .semantics { contentDescription = "Leave driving mode" }
            ) {
                Text("Go back")
            }
        }
    }
}
