package org.osm.voicenotes.core.model

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Visual & semantic classification of horizontal GPS accuracy at the moment of voice capture.
 * Helps reviewers immediately spot notes taken under weak satellite coverage.
 */
@Serializable
enum class GpsConfidence {
    /** High confidence: horizontal accuracy <= 10 meters (Green badge). */
    HIGH,

    /** Moderate confidence: horizontal accuracy > 10 meters and <= 35 meters (Amber badge). */
    MODERATE,

    /** Low confidence: horizontal accuracy > 35 meters (Red badge; pin adjustment recommended). */
    LOW,

    /** Location fix timed out or permission was missing during capture; manual pin placement required. */
    MISSING
}

/**
 * Cardinal directions used by accessible pin-nudge controls in the review screen
 * so screen-reader and keyboard users can adjust a pin without touch-dragging the map.
 */
enum class CardinalDirection {
    NORTH,
    SOUTH,
    EAST,
    WEST
}

/**
 * High-accuracy geographical coordinates and movement metadata locked when a voice note starts.
 *
 * @property latitude WGS84 latitude in decimal degrees.
 * @property longitude WGS84 longitude in decimal degrees.
 * @property accuracyMeters Horizontal radius of 68% confidence in meters.
 * @property bearingDegrees Optional compass heading/bearing in degrees (0..360) at capture time.
 * @property speedMetersPerSecond Optional travel speed in meters per second at capture time.
 * @property capturedAt Exact UTC timestamp when the GPS fix was locked.
 * @property isMissingFix True when GPS timed out or permissions were unavailable and a fallback placeholder is used.
 */
@Serializable
data class GeoLocation(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val bearingDegrees: Float? = null,
    val speedMetersPerSecond: Float? = null,
    val capturedAt: Instant,
    val isMissingFix: Boolean = false
) {
    /**
     * Evaluates the [GpsConfidence] tier based on [accuracyMeters] and [isMissingFix].
     */
    val confidence: GpsConfidence
        get() = when {
            isMissingFix || accuracyMeters.isNaN() || accuracyMeters <= 0f -> GpsConfidence.MISSING
            accuracyMeters <= HIGH_CONFIDENCE_THRESHOLD_METERS -> GpsConfidence.HIGH
            accuracyMeters <= MODERATE_CONFIDENCE_THRESHOLD_METERS -> GpsConfidence.MODERATE
            else -> GpsConfidence.LOW
        }

    companion object {
        const val HIGH_CONFIDENCE_THRESHOLD_METERS = 10f
        const val MODERATE_CONFIDENCE_THRESHOLD_METERS = 35f
        private const val EARTH_RADIUS_METERS = 6_371_000.0

        /**
         * Creates a placeholder [GeoLocation] when GPS times out or location permission is denied
         * so the user's audio recording and transcription are still staged safely.
         */
        fun missingLocationPlaceholder(capturedAt: Instant): GeoLocation = GeoLocation(
            latitude = 0.0,
            longitude = 0.0,
            accuracyMeters = Float.MAX_VALUE,
            bearingDegrees = null,
            speedMetersPerSecond = null,
            capturedAt = capturedAt,
            isMissingFix = true
        )

        /**
         * Computes the great-circle distance in meters between two WGS84 coordinate pairs
         * using the Haversine formula.
         */
        fun distanceMetersBetween(
            lat1: Double,
            lon1: Double,
            lat2: Double,
            lon2: Double
        ): Double {
            val dLat = (lat2 - lat1) * PI / 180.0
            val dLon = (lon2 - lon1) * PI / 180.0
            val radLat1 = lat1 * PI / 180.0
            val radLat2 = lat2 * PI / 180.0

            val a = sin(dLat / 2.0).pow(2.0) +
                cos(radLat1) * cos(radLat2) * sin(dLon / 2.0).pow(2.0)
            val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
            return EARTH_RADIUS_METERS * c
        }

        /**
         * Shifts a coordinate pair by [stepMeters] in the given [direction].
         * Used by accessible pin-nudge buttons (Default: 5 meters per press).
         */
        fun nudgeCoordinates(
            latitude: Double,
            longitude: Double,
            direction: CardinalDirection,
            stepMeters: Double = 5.0
        ): Pair<Double, Double> {
            val latDeltaDegrees = (stepMeters / EARTH_RADIUS_METERS) * (180.0 / PI)
            val cosLat = cos(latitude * PI / 180.0).coerceAtLeast(0.0001)
            val lonDeltaDegrees = (stepMeters / (EARTH_RADIUS_METERS * cosLat)) * (180.0 / PI)

            return when (direction) {
                CardinalDirection.NORTH -> (latitude + latDeltaDegrees).coerceIn(-85.0, 85.0) to longitude
                CardinalDirection.SOUTH -> (latitude - latDeltaDegrees).coerceIn(-85.0, 85.0) to longitude
                CardinalDirection.EAST -> latitude to normalizeLongitude(longitude + lonDeltaDegrees)
                CardinalDirection.WEST -> latitude to normalizeLongitude(longitude - lonDeltaDegrees)
            }
        }

        private fun normalizeLongitude(lon: Double): Double {
            var normalized = lon
            while (normalized > 180.0) normalized -= 360.0
            while (normalized < -180.0) normalized += 360.0
            return normalized
        }
    }
}

/**
 * Type alias matching the plan's `Coordinates` reference to [GeoLocation].
 */
typealias Coordinates = GeoLocation
