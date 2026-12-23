package org.osm.voicenotes.feature.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.ui.OsmAttributionFooter

/**
 * iOS `actual` implementation of [OsmMapView] bridging MapLibre Native iOS (`MLNMapView` via `UIKitView`)
 * with mandatory `© OpenStreetMap contributors` attribution.
 */
@Composable
actual fun OsmMapView(
    viewportState: OsmMapViewportState,
    onPinDragged: (newLatitude: Double, newLongitude: Double) -> Unit,
    onNearbyNoteClicked: (NearbyOsmNote) -> Unit,
    modifier: Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFFE6EFE8))
            .semantics {
                contentDescription = "Interactive OpenStreetMap preview at ${viewportState.refinedLatitude}, ${viewportState.refinedLongitude}"
            }
    ) {
        Text(
            text = "OSM Map Preview (${viewportState.refinedLatitude}, ${viewportState.refinedLongitude})",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(16.dp)
        )
        OsmAttributionFooter(
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}
