package org.osm.voicenotes.feature.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.ui.OsmAttributionFooter

/**
 * Android `actual` implementation of [OsmMapView] backed by MapLibre Native (`org.maplibre.android.maps.MapView`)
 * with an interactive accuracy & draggable-pin overlay, compass heading readout, nearby OSM note chips,
 * and mandatory `© OpenStreetMap contributors` attribution.
 */
@Composable
actual fun OsmMapView(
    viewportState: OsmMapViewportState,
    onPinDragged: (newLatitude: Double, newLongitude: Double) -> Unit,
    onNearbyNoteClicked: (NearbyOsmNote) -> Unit,
    modifier: Modifier
) {
    val context = LocalContext.current
    val styleJson = remember(viewportState) { viewportState.buildOsmRasterStyleJson() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFFE6EFE8))
            .semantics {
                contentDescription = "Interactive OpenStreetMap preview centered at latitude " +
                    "${viewportState.refinedLatitude}, longitude ${viewportState.refinedLongitude}, " +
                    "GPS accuracy ${viewportState.capturedLocation.accuracyMeters.toInt()} meters"
            }
    ) {
        // Native MapLibre AndroidView
        AndroidView(
            factory = { ctx ->
                runCatching { MapLibre.getInstance(ctx) }
                MapView(ctx).apply {
                    onCreate(null)
                    getMapAsync { map ->
                        map.setStyle( org.maplibre.android.maps.Style.Builder().fromJson(styleJson) )
                        map.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(viewportState.refinedLatitude, viewportState.refinedLongitude))
                            .zoom(viewportState.zoomLevel)
                            .build()
                    }
                }
            },
            update = { mapView ->
                mapView.getMapAsync { map ->
                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(viewportState.refinedLatitude, viewportState.refinedLongitude))
                        .zoom(viewportState.zoomLevel)
                        .build()
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Interactive Accuracy Circle + Draggable Pin + Nearby Note Canvas Overlay
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(viewportState.refinedLatitude, viewportState.refinedLongitude) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        // Convert pixel drag delta to approximate WGS84 degree delta at zoom 17.5
                        val latDelta = -dragAmount.y * 0.000005
                        val lonDelta = dragAmount.x * 0.000005
                        onPinDragged(
                            viewportState.refinedLatitude + latDelta,
                            viewportState.refinedLongitude + lonDelta
                        )
                    }
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val accuracyRadiusPx = (viewportState.capturedLocation.accuracyMeters * 3.5f)
                .coerceIn(24f, size.minDimension * 0.42f)

            // Translucent GPS accuracy circle
            drawCircle(
                color = Color(0x331E8E3E),
                radius = accuracyRadiusPx,
                center = center
            )
            drawCircle(
                color = Color(0xFF1E8E3E),
                radius = accuracyRadiusPx,
                center = center,
                style = Stroke(width = 3f)
            )

            // Draggable Staged Note Pin
            drawCircle(
                color = Color(0xFFD93025),
                radius = 18f,
                center = center
            )
            drawCircle(
                color = Color.White,
                radius = 7f,
                center = center
            )
        }

        // Top Coordinate + Compass Bearing Overlay Bar
        Surface(
            color = Color(0xD9111411),
            contentColor = Color.White,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(
                    text = "Pin: ${formatCoord(viewportState.refinedLatitude)}, ${formatCoord(viewportState.refinedLongitude)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                viewportState.capturedLocation.bearingDegrees?.let { bearing ->
                    val speedText = viewportState.capturedLocation.speedMetersPerSecond?.let { " • ${it}m/s" }.orEmpty()
                    Text(
                        text = "Heading: ${bearing.toInt()}°$speedText",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        // Nearby Open OSM Note Marker Chips
        if (viewportState.nearbyOpenNotes.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, end = 10.dp, bottom = 36.dp)
            ) {
                viewportState.nearbyOpenNotes.take(3).forEach { nearby ->
                    AssistChip(
                        onClick = { onNearbyNoteClicked(nearby) },
                        label = {
                            Text("OSM #${nearby.osmNoteId} (${nearby.distanceMeters.toInt()}m)")
                        }
                    )
                }
            }
        }

        // Mandatory OpenStreetMap Attribution Footer
        OsmAttributionFooter(
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

private fun formatCoord(value: Double): String {
    val scaled = kotlin.math.round(value * 100_000.0) / 100_000.0
    return scaled.toString()
}
