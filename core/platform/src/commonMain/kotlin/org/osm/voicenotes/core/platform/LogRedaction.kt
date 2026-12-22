package org.osm.voicenotes.core.platform

import kotlin.math.round

/**
 * Privacy rules for the diagnostic log.
 *
 * - By default note text is reduced to a character count and coordinates are rounded to about 100 m.
 * - With full detail switched on, note text and exact coordinates are kept.
 * - OAuth tokens, login codes and authorisation headers are removed in both modes.
 */
object LogRedaction {

    private const val REDACTED = "<redacted>"

    /** Three decimal places of a degree are roughly 100 m. */
    private const val COARSE_DEGREE_FACTOR = 1_000.0

    /** `Authorization: ...` headers, up to the end of the line or the next list separator. */
    private val authorizationHeader = Regex("(?i)\\b(authorization)\\s*[:=]\\s*[^\\r\\n,\\]]+")

    /** Bearer tokens that appear outside a header. */
    private val bearerToken = Regex("(?i)\\b(bearer)\\s+[A-Za-z0-9._~+/=\\-]{8,}")

    /** OAuth values in query strings or form bodies. */
    private val secretParameter = Regex(
        "(?i)\\b(access_token|refresh_token|client_secret|code_verifier|code_challenge|code|state)=[^&\\s\"'\\],]+"
    )

    /** OAuth values inside JSON. */
    private val secretJsonField = Regex(
        "(?i)\"(access_token|refresh_token|client_secret|code_verifier)\"\\s*:\\s*\"[^\"]*\"?"
    )

    /**
     * JSON parser errors quote the raw response, which can hold tokens, note text or coordinates.
     * The quoted input can be cut mid-value, so it is dropped in both modes.
     */
    private val quotedJsonInput = Regex("JSON input:[^\\n]*")

    /** The query part of any URL: OpenStreetMap requests carry note text and coordinates there. */
    private val urlQuery = Regex("([A-Za-z][A-Za-z0-9+.\\-]*://[^\\s?\"'\\]]+)\\?[^\\s\"'\\]]*")

    /** Formats user-written or transcribed note text for the log. */
    fun noteText(text: String, fullDetail: Boolean = AppLog.isFullDetailEnabled): String =
        if (fullDetail) "\"$text\"" else "<${text.length} chars>"

    /** Formats a position for the log. */
    fun coordinates(
        latitude: Double,
        longitude: Double,
        fullDetail: Boolean = AppLog.isFullDetailEnabled
    ): String =
        if (fullDetail) {
            "$latitude, $longitude"
        } else {
            "~${coarsen(latitude)}, ~${coarsen(longitude)}"
        }

    /** Removes credentials (always) and URL parameters (unless [fullDetail]) from free-form text. */
    fun scrub(message: String, fullDetail: Boolean): String {
        var scrubbed = message
            .replace(authorizationHeader, "\$1: $REDACTED")
            .replace(bearerToken, "\$1 $REDACTED")
            .replace(secretParameter, "\$1=$REDACTED")
            .replace(secretJsonField, "\"\$1\":\"$REDACTED\"")
            .replace(quotedJsonInput, "JSON input: $REDACTED")
        if (!fullDetail) {
            scrubbed = scrubbed.replace(urlQuery, "\$1?$REDACTED")
        }
        return scrubbed
    }

    private fun coarsen(degrees: Double): Double = round(degrees * COARSE_DEGREE_FACTOR) / COARSE_DEGREE_FACTOR
}
