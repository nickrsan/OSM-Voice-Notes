package org.osm.voicenotes.feature.map

import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.GeoLocation
import kotlin.test.Test
import kotlin.test.assertTrue

class OsmMapViewportTest {

    @Test
    fun styleJsonIncludesMandatoryOpenStreetMapAttributionAndTileUrl() {
        val loc = GeoLocation(
            latitude = 47.6062,
            longitude = -122.3321,
            accuracyMeters = 6.0f,
            capturedAt = Instant.fromEpochMilliseconds(1_735_000_000_000L)
        )
        val viewport = OsmMapViewportState(
            capturedLocation = loc,
            refinedLatitude = loc.latitude,
            refinedLongitude = loc.longitude
        )

        val styleJson = viewport.buildOsmRasterStyleJson()
        assertTrue(styleJson.contains("© OpenStreetMap contributors"))
        assertTrue(styleJson.contains("https://www.openstreetmap.org/copyright"))
        assertTrue(styleJson.contains("https://tile.openstreetmap.org/{z}/{x}/{y}.png"))
    }

    @Test
    fun offlineTileCacheHelperComputesValidBoundingBoxAroundStagedNote() {
        val box = OfflineTileCacheHelper.computeOfflineRegionForCoordinate(
            latitude = 47.6062,
            longitude = -122.3321,
            radiusMeters = 300.0
        )

        assertTrue(box.minLatitude < 47.6062 && box.maxLatitude > 47.6062)
        assertTrue(box.minLongitude < -122.3321 && box.maxLongitude > -122.3321)
    }
}
