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

    /** Builds the public web URL for viewing a specific OSM element (`node`, `way`, `relation`). */
    fun elementWebUrl(elementType: OsmElementType, elementId: Long): String =
        "$webBaseUrl/${elementType.osmApiPathSegment}/$elementId"

    /** Builds the public web URL for viewing an OpenStreetMap changeset by ID. */
    fun changesetWebUrl(changesetId: Long): String = "$webBaseUrl/changeset/$changesetId"

    companion object {
        /** Mandatory descriptive User-Agent complying with the OSM API and Tile Usage Policy. */
        const val OSM_USER_AGENT = "OSM-Voice-Notes-KMP/0.1.0 (https://github.com/nickrsan/osm-voice-notes)"
        const val DEFAULT_OAUTH_REDIRECT_URI = "osmvoicenotes://oauth/callback"
        val REQUIRED_OAUTH_SCOPES = listOf("write_notes", "write_api", "read_prefs")
    }
}

/**
 * OAuth 2.0 client IDs of this app's registrations on OpenStreetMap, one per [OsmEnvironment],
 * because the Sandbox and Production are separate servers with separate registrations.
 *
 * The values are supplied when the app is built. A blank value means that the build has no ID
 * for that server, so signing in to it is not possible. The IDs are public identifiers: the
 * app signs in with PKCE and has no client secret.
 */
data class OsmOAuthClientIds(
    val sandbox: String = "",
    val production: String = ""
) {
    /** The client ID registered on the server of [environment]; blank if there is none. */
    fun forEnvironment(environment: OsmEnvironment): String = when (environment) {
        OsmEnvironment.SANDBOX -> sandbox
        OsmEnvironment.PRODUCTION -> production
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
    val scope: String = "write_notes write_api read_prefs",
    val authenticatedAt: Instant
) {
    /**
     * The token to send to the server of [target], or null if this sign-in cannot be used there.
     * A token is only ever sent to the server that issued it, so requests take it from here
     * rather than from [accessToken].
     */
    fun accessTokenFor(target: OsmEnvironment): String? =
        accessToken.takeIf { target == environment && it.isNotBlank() }

    /**
     * True if the active OAuth 2.0 token includes `write_api` permission required for
     * opening OSM changesets and uploading tags to `Node`, `Way`, or `Relation` elements.
     */
    val hasWriteApiScope: Boolean
        get() = scope.split(" ", ",").any { it.trim().equals("write_api", ignoreCase = true) }
}

/**
 * Packaging and execution strategy for the on-device AI tag suggestion engine.
 */
@Serializable
enum class OnDeviceAiModelMode(
    val displayName: String,
    val description: String
) {
    AUTO_HYBRID(
        displayName = "Hybrid On-Device AI (System Gemini Nano / AICore + OSM Preset Schema)",
        description = "Zero APK bloat: uses OS-managed Gemini Nano / Apple Foundation Model when available alongside the bundled OpenStreetMap preset & wiki catalog."
    ),
    DOWNLOADED_MEDIAPIPE_LLM(
        displayName = "Downloaded MediaPipe On-Device Model (.task) + OSM Preset Schema",
        description = "Uses an on-demand downloaded quantized MediaPipe SLM alongside the OpenStreetMap preset & wiki catalog."
    ),
    PRESET_SCHEMA_ONLY(
        displayName = "Deterministic OSM Preset & Wiki Matcher Only",
        description = "Ultra-fast local keyword, synonym, and attribute extraction grounded strictly in the bundled OpenStreetMap preset & wiki catalog."
    )
}

/**
 * User-configurable application preferences managed in `:feature:settings`.
 * Note: [aiTagSuggestionsEnabled] defaults to `false` (opt-in) per user preference.
 */
@Serializable
data class AppSettings(
    val osmEnvironment: OsmEnvironment = OsmEnvironment.SANDBOX,
    val postCaptureNotificationEnabled: Boolean = true,
    val offlineTileCacheMaxMegabytes: Int = 250,
    val retainAudioAfterUpload: Boolean = false,
    val gpsTimeoutMillis: Long = 8_000L,
    val nearbyNotesRadiusMeters: Double = 150.0,
    val aiTagSuggestionsEnabled: Boolean = false,
    val onDeviceAiModelMode: OnDeviceAiModelMode = OnDeviceAiModelMode.AUTO_HYBRID,
    val downloadedAiModelPath: String? = null,
    /** Keeps full note text and exact coordinates in the diagnostic log (redacted by default). */
    val diagnosticFullDetailEnabled: Boolean = false,
    /** Ends a recording after [silenceTimeoutSeconds] without speech. */
    val autoStopOnSilenceEnabled: Boolean = true,
    /** Between [MIN_SILENCE_TIMEOUT_SECONDS] and [MAX_SILENCE_TIMEOUT_SECONDS]. */
    val silenceTimeoutSeconds: Int = 4,
    /** Plays short tones when a recording starts and stops. */
    val captureSoundCuesEnabled: Boolean = true
) {
    companion object {
        const val MIN_SILENCE_TIMEOUT_SECONDS = 2
        const val MAX_SILENCE_TIMEOUT_SECONDS = 10
    }
}
