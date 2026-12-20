package org.osm.voicenotes.core.model

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

/**
 * Represents an existing OpenStreetMap Note returned by `GET /api/0.6/notes.json?bbox=...`
 * near the user's captured coordinates to prevent duplicate note submissions.
 */
@Serializable
data class NearbyOsmNote(
    val osmNoteId: Long,
    val latitude: Double,
    val longitude: Double,
    val distanceMeters: Double,
    val status: String,
    val initialCommentText: String,
    val createdAtIso: String
) {
    val isOpen: Boolean
        get() = status.equals("open", ignoreCase = true)
}

/**
 * OpenStreetMap API & OAuth 2.0 target environment.
 * Debug builds and automated tests default to [SANDBOX] to prevent test spam on live OSM.
 */
@Serializable
enum class OsmEnvironment(
    val displayName: String,
    val apiBaseUrl: String,
    val webBaseUrl: String,
    val oauthAuthorizeUrl: String,
    val oauthTokenUrl: String
) {
    SANDBOX(
        displayName = "OSM Development Sandbox (master.apis.dev.openstreetmap.org)",
        apiBaseUrl = "https://master.apis.dev.openstreetmap.org",
        webBaseUrl = "https://master.apis.dev.openstreetmap.org",
        oauthAuthorizeUrl = "https://master.apis.dev.openstreetmap.org/oauth2/authorize",
        oauthTokenUrl = "https://master.apis.dev.openstreetmap.org/oauth2/token"
    ),
    PRODUCTION(
        displayName = "OpenStreetMap Production (openstreetmap.org)",
        apiBaseUrl = "https://api.openstreetmap.org",
        webBaseUrl = "https://www.openstreetmap.org",
        oauthAuthorizeUrl = "https://www.openstreetmap.org/oauth2/authorize",
        oauthTokenUrl = "https://www.openstreetmap.org/oauth2/token"
    );

    /** Builds the public web URL for viewing a specific OSM note by ID. */
    fun noteWebUrl(osmNoteId: Long): String = "$webBaseUrl/note/$osmNoteId"

    companion object {
        /** Mandatory descriptive User-Agent complying with the OSM API and Tile Usage Policy. */
        const val OSM_USER_AGENT = "OSM-Voice-Notes-KMP/0.1.0 (https://github.com/nickrsan/osm-voice-notes)"
        const val DEFAULT_OAUTH_REDIRECT_URI = "osmvoicenotes://oauth/callback"
        val REQUIRED_OAUTH_SCOPES = listOf("write_notes", "read_prefs")
    }
}

/**
 * Authenticated OpenStreetMap user profile and OAuth2 token metadata.
 */
@Serializable
data class OsmUserProfile(
    val osmUserId: Long,
    val displayName: String,
    val avatarUrl: String? = null,
    val environment: OsmEnvironment,
    val accessToken: String,
    val scope: String = "write_notes read_prefs",
    val authenticatedAt: Instant
)

/**
 * User-configurable application preferences managed in `:feature:settings`.
 */
@Serializable
data class AppSettings(
    val osmEnvironment: OsmEnvironment = OsmEnvironment.SANDBOX,
    val postCaptureNotificationEnabled: Boolean = true,
    val offlineTileCacheMaxMegabytes: Int = 250,
    val retainAudioAfterUpload: Boolean = false,
    val gpsTimeoutMillis: Long = 8_000L,
    val nearbyNotesRadiusMeters: Double = 150.0
)
