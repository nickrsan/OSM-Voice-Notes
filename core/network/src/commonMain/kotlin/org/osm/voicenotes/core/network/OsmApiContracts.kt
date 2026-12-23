package org.osm.voicenotes.core.network

import org.osm.voicenotes.core.model.NearbyOsmElement
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmOAuthClientIds
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.TagChangesetUploadResult
import org.osm.voicenotes.core.model.TagUploadTarget

/**
 * Classified HTTP/Network error returned by OpenStreetMap API v0.6 operations
 * so callers and background sync workers can distinguish auth expiration (401)
 * from rate-limiting (429) or transient server errors (5xx).
 */
class OsmApiException(
    val httpStatusCode: Int?,
    override val message: String,
    val isRetriable: Boolean = httpStatusCode == null || httpStatusCode == 429 || httpStatusCode in 500..599,
    val isUnauthorized: Boolean = httpStatusCode == 401
) : Exception(message)

/**
 * Client contract for OpenStreetMap Notes API v0.6 (`GET /api/0.6/notes.json`,
 * `POST /api/0.6/notes.json`, and `POST /api/0.6/notes/{id}/comment.json`).
 */
interface OsmNotesApiClient {
    suspend fun fetchNearbyOpenNotes(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double = 150.0,
        environment: OsmEnvironment = OsmEnvironment.SANDBOX
    ): Result<List<NearbyOsmNote>>

    suspend fun createNote(
        latitude: Double,
        longitude: Double,
        text: String,
        accessToken: String?,
        environment: OsmEnvironment = OsmEnvironment.SANDBOX
    ): Result<Long>

    suspend fun commentOnNote(
        osmNoteId: Long,
        text: String,
        accessToken: String?,
        environment: OsmEnvironment = OsmEnvironment.SANDBOX
    ): Result<Long>
}

/**
 * Contract for OpenStreetMap OAuth 2.0 Authorization Code flow with PKCE.
 */
interface OsmOAuthClient {
    suspend fun buildAuthorizationRequestUrl(
        clientId: String,
        redirectUri: String = OsmEnvironment.DEFAULT_OAUTH_REDIRECT_URI,
        environment: OsmEnvironment = OsmEnvironment.SANDBOX
    ): String

    /**
     * Exchanges [code] for a token on the server where the sign-in started, using that server's
     * entry in [clientIds]. The user may have selected another server in the meantime.
     */
    suspend fun handleAuthorizationCallback(
        code: String,
        state: String,
        clientIds: OsmOAuthClientIds,
        redirectUri: String = OsmEnvironment.DEFAULT_OAUTH_REDIRECT_URI
    ): Result<OsmUserProfile>
}

/**
 * Client contract for OpenStreetMap Map & Changeset API v0.6 (`GET /api/0.6/map.json?bbox=...`,
 * `PUT /api/0.6/changeset/create`, `PUT /api/0.6/node/create`, `PUT /api/0.6/{node|way|relation}/{id}`,
 * and `PUT /api/0.6/changeset/{id}/close`).
 *
 * Supports creating a new point (`Node`) or attaching tags to an existing `Node`, `Way`, or `Relation`.
 */
interface OsmElementApiClient {
    suspend fun fetchNearbyElements(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double = 60.0,
        environment: OsmEnvironment = OsmEnvironment.SANDBOX
    ): Result<List<NearbyOsmElement>>

    suspend fun uploadTagChangeset(
        target: TagUploadTarget,
        tagsToApply: Map<String, String>,
        changesetComment: String,
        accessToken: String,
        environment: OsmEnvironment = OsmEnvironment.SANDBOX
    ): Result<TagChangesetUploadResult>
}
