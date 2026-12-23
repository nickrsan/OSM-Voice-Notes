package org.osm.voicenotes.feature.map

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmElement
import org.osm.voicenotes.core.model.NearbyOsmNote
import kotlin.math.PI
import kotlin.math.cos

/**
 * Immutable state model driving the interactive OpenStreetMap review map (`OsmMapView`).
 */
data class OsmMapViewportState(
    val capturedLocation: GeoLocation,
    val refinedLatitude: Double,
    val refinedLongitude: Double,
    val zoomLevel: Double = 17.5,
    val nearbyOpenNotes: List<NearbyOsmNote> = emptyList(),
    val selectedNearbyOsmNoteId: Long? = null,
    val nearbyElements: List<NearbyOsmElement> = emptyList(),
    val selectedNearbyElementId: Long? = null
) {
    /**
     * Generates a valid MapLibre Style JSON specification backed by official OpenStreetMap
     * standard tiles with mandatory `© OpenStreetMap contributors` attribution.
     */
    fun buildOsmRasterStyleJson(): String = """
        {
          "version": 8,
          "name": "OpenStreetMap Standard",
          "sources": {
            "osm-raster-tiles": {
              "type": "raster",
              "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
              "tileSize": 256,
              "attribution": "© OpenStreetMap contributors (https://www.openstreetmap.org/copyright)"
            }
          },
          "layers": [
            {
              "id": "osm-raster-layer",
              "type": "raster",
              "source": "osm-raster-tiles",
              "minzoom": 0,
              "maxzoom": 19
            }
          ]
        }
    """.trimIndent()
}

/**
 * Computes offline tile bounding-box regions around staged note coordinates so mappers can
 * review and refine pins even before returning to Wi-Fi / cellular coverage.
 */
object OfflineTileCacheHelper {
    data class TileBoundingBox(
        val minLatitude: Double,
        val minLongitude: Double,
        val maxLatitude: Double,
        val maxLongitude: Double,
        val minZoom: Int = 15,
        val maxZoom: Int = 18
    )

    fun computeOfflineRegionForCoordinate(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double = 300.0
    ): TileBoundingBox {
        val earthRadius = 6_371_000.0
        val latDelta = (radiusMeters / earthRadius) * (180.0 / PI)
        val cosLat = cos(latitude * PI / 180.0).coerceAtLeast(0.0001)
        val lonDelta = (radiusMeters / (earthRadius * cosLat)) * (180.0 / PI)
        return TileBoundingBox(
            minLatitude = (latitude - latDelta).coerceIn(-85.0, 85.0),
            minLongitude = (longitude - lonDelta).coerceIn(-180.0, 180.0),
            maxLatitude = (latitude + latDelta).coerceIn(-85.0, 85.0),
            maxLongitude = (longitude + lonDelta).coerceIn(-180.0, 180.0)
        )
    }
}

/**
 * Multiplatform composable rendering an interactive MapLibre OpenStreetMap view with:
 * - Translucent horizontal GPS accuracy circle (`capturedLocation.accuracyMeters`)
 * - Optional compass bearing indicator (`capturedLocation.bearingDegrees`)
 * - Draggable marker for the refined note position (`refinedLatitude`, `refinedLongitude`)
 * - Nearby open OSM note pins (`nearbyOpenNotes`)
 * - Mandatory visible `© OpenStreetMap contributors` attribution footer
 */
@Composable
expect fun OsmMapView(
    viewportState: OsmMapViewportState,
    onPinDragged: (newLatitude: Double, newLongitude: Double) -> Unit,
    onNearbyNoteClicked: (NearbyOsmNote) -> Unit,
    modifier: Modifier = Modifier
)
