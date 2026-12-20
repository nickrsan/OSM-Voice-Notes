package org.osm.voicenotes.core.network

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.datetime.Clock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.platform.SecureAuthStorage
import kotlin.math.PI
import kotlin.math.cos

/**
 * Creates a configured Ktor [HttpClient] with kotlinx.serialization JSON support.
 */
fun createOsmHttpClient(baseClient: HttpClient = HttpClient()): HttpClient {
    return baseClient.config {
        install(ContentNegotiation) {
            json(
                Json {
                    ignoreUnknownKeys = true
                    isLenient = true
                    explicitNulls = false
                }
            )
        }
    }
}

@Serializable
internal data class OsmNotesFeatureCollectionDto(
    val type: String = "FeatureCollection",
    val features: List<OsmNoteFeatureDto> = emptyList()
)

@Serializable
internal data class OsmNoteFeatureDto(
    val type: String = "Feature",
    val geometry: OsmGeometryDto,
    val properties: OsmNotePropertiesDto
)

@Serializable
internal data class OsmGeometryDto(
    val type: String = "Point",
    val coordinates: List<Double> = emptyList() // [longitude, latitude] per GeoJSON spec
)

@Serializable
internal data class OsmNotePropertiesDto(
    val id: Long,
    val status: String = "open",
    @SerialName("date_created")
    val dateCreated: String = "",
    val comments: List<OsmNoteCommentDto> = emptyList()
)

@Serializable
internal data class OsmNoteCommentDto(
    val date: String = "",
    val text: String = "",
    val action: String = ""
)

@Serializable
internal data class OsmOAuthTokenResponseDto(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("token_type")
    val tokenType: String = "Bearer",
    val scope: String = "write_notes read_prefs"
)

@Serializable
internal data class OsmUserDetailsWrapperDto(
    val user: OsmUserDetailsDto
)

@Serializable
internal data class OsmUserDetailsDto(
    val id: Long,
    @SerialName("display_name")
    val displayName: String,
    val img: OsmUserAvatarDto? = null
)

@Serializable
internal data class OsmUserAvatarDto(
    val href: String? = null
)

/**
 * Ktor implementation of [OsmNotesApiClient] communicating with OpenStreetMap API v0.6
 * (`GET /api/0.6/notes.json`, `POST /api/0.6/notes.json`, `POST /api/0.6/notes/{id}/comment.json`).
 *
 * Enforces the mandatory custom `User-Agent` header (`OsmEnvironment.OSM_USER_AGENT`) on every request.
 */
class KtorOsmNotesApiClient(
    private val httpClient: HttpClient = createOsmHttpClient()
) : OsmNotesApiClient {

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun fetchNearbyOpenNotes(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        environment: OsmEnvironment
    ): Result<List<NearbyOsmNote>> = runCatching {
        val (minLon, minLat, maxLon, maxLat) = computeBoundingBox(
            latitude = latitude,
            longitude = longitude,
            radiusMeters = radiusMeters
        )
        val bboxParam = "$minLon,$minLat,$maxLon,$maxLat"

        val response = httpClient.get("${environment.apiBaseUrl}/api/0.6/notes.json") {
            header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
            parameter("bbox", bboxParam)
            parameter("closed", "0")
        }

        if (!response.status.isSuccess()) {
            throw OsmApiException(
                httpStatusCode = response.status.value,
                message = "OSM nearby notes request failed with HTTP ${response.status.value}: ${response.bodyAsText()}"
            )
        }

        val collection = jsonParser.decodeFromString<OsmNotesFeatureCollectionDto>(response.bodyAsText())
        collection.features.mapNotNull { feature ->
            val coords = feature.geometry.coordinates
            if (coords.size < 2) return@mapNotNull null
            val noteLon = coords[0]
            val noteLat = coords[1]
            val distance = GeoLocation.distanceMetersBetween(
                lat1 = latitude,
                lon1 = longitude,
                lat2 = noteLat,
                lon2 = noteLon
            )
            NearbyOsmNote(
                osmNoteId = feature.properties.id,
                latitude = noteLat,
                longitude = noteLon,
                distanceMeters = distance,
                status = feature.properties.status,
                initialCommentText = feature.properties.comments.firstOrNull()?.text.orEmpty(),
                createdAtIso = feature.properties.dateCreated
            )
        }.filter { it.isOpen && it.distanceMeters <= radiusMeters * 1.3 }
            .sortedBy { it.distanceMeters }
    }

    override suspend fun createNote(
        latitude: Double,
        longitude: Double,
        text: String,
        accessToken: String?,
        environment: OsmEnvironment
    ): Result<Long> = runCatching {
        val response = httpClient.post("${environment.apiBaseUrl}/api/0.6/notes.json") {
            header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
            if (!accessToken.isNullOrBlank()) {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
            parameter("lat", latitude.toString())
            parameter("lon", longitude.toString())
            parameter("text", text)
        }

        if (!response.status.isSuccess()) {
            throw OsmApiException(
                httpStatusCode = response.status.value,
                message = "Failed to create OSM note (HTTP ${response.status.value}): ${response.bodyAsText()}"
            )
        }

        val createdFeature = jsonParser.decodeFromString<OsmNoteFeatureDto>(response.bodyAsText())
        createdFeature.properties.id
    }

    override suspend fun commentOnNote(
        osmNoteId: Long,
        text: String,
        accessToken: String?,
        environment: OsmEnvironment
    ): Result<Long> = runCatching {
        val response = httpClient.post("${environment.apiBaseUrl}/api/0.6/notes/$osmNoteId/comment.json") {
            header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
            if (!accessToken.isNullOrBlank()) {
                header(HttpHeaders.Authorization, "Bearer $accessToken")
            }
            parameter("text", text)
        }

        if (!response.status.isSuccess()) {
            throw OsmApiException(
                httpStatusCode = response.status.value,
                message = "Failed to comment on OSM note #$osmNoteId (HTTP ${response.status.value}): ${response.bodyAsText()}"
            )
        }

        val updatedFeature = jsonParser.decodeFromString<OsmNoteFeatureDto>(response.bodyAsText())
        updatedFeature.properties.id
    }

    private data class BoundingBox(
        val minLon: Double,
        val minLat: Double,
        val maxLon: Double,
        val maxLat: Double
    )

    private fun computeBoundingBox(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double
    ): BoundingBox {
        val earthRadiusMeters = 6_371_000.0
        val latDelta = (radiusMeters / earthRadiusMeters) * (180.0 / PI)
        val cosLat = cos(latitude * PI / 180.0).coerceAtLeast(0.0001)
        val lonDelta = (radiusMeters / (earthRadiusMeters * cosLat)) * (180.0 / PI)
        return BoundingBox(
            minLon = (longitude - lonDelta).coerceIn(-180.0, 180.0),
            minLat = (latitude - latDelta).coerceIn(-85.0, 85.0),
            maxLon = (longitude + lonDelta).coerceIn(-180.0, 180.0),
            maxLat = (latitude + latDelta).coerceIn(-85.0, 85.0)
        )
    }
}

/**
 * Manages OpenStreetMap OAuth 2.0 Authorization Code flow with PKCE (`S256`),
 * exchanges authorization codes for access tokens, fetches `/api/0.6/user/details.json`,
 * and persists the authenticated [OsmUserProfile] in [SecureAuthStorage].
 */
class OsmAuthManager(
    private val httpClient: HttpClient = createOsmHttpClient(),
    private val authStorage: SecureAuthStorage,
    private val clock: Clock = Clock.System
) : OsmOAuthClient {

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun buildAuthorizationRequestUrl(
        clientId: String,
        redirectUri: String,
        environment: OsmEnvironment
    ): String {
        val codeVerifier = PkceGenerator.generateCodeVerifier()
        val codeChallenge = PkceGenerator.computeS256CodeChallenge(codeVerifier)
        val state = PkceGenerator.generateStateToken()

        authStorage.savePendingPkceVerifier(
            state = state,
            codeVerifier = codeVerifier,
            environment = environment
        )

        return URLBuilder(environment.oauthAuthorizeUrl).apply {
            parameters.append("response_type", "code")
            parameters.append("client_id", clientId)
            parameters.append("redirect_uri", redirectUri)
            parameters.append("scope", OsmEnvironment.REQUIRED_OAUTH_SCOPES.joinToString(" "))
            parameters.append("code_challenge", codeChallenge)
            parameters.append("code_challenge_method", "S256")
            parameters.append("state", state)
        }.buildString()
    }

    override suspend fun handleAuthorizationCallback(
        code: String,
        state: String,
        clientId: String,
        redirectUri: String
    ): Result<OsmUserProfile> = runCatching {
        val (codeVerifier, environment) = authStorage.consumePendingPkceVerifier(state)
            ?: throw IllegalStateException("OAuth state mismatch or expired PKCE session")

        val tokenResponse = httpClient.submitForm(
            url = environment.oauthTokenUrl,
            formParameters = Parameters.build {
                append("grant_type", "authorization_code")
                append("code", code)
                append("redirect_uri", redirectUri)
                append("client_id", clientId)
                append("code_verifier", codeVerifier)
            }
        ) {
            header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
        }

        if (!tokenResponse.status.isSuccess()) {
            throw OsmApiException(
                httpStatusCode = tokenResponse.status.value,
                message = "OAuth2 token exchange failed (HTTP ${tokenResponse.status.value}): ${tokenResponse.bodyAsText()}"
            )
        }

        val tokenDto = jsonParser.decodeFromString<OsmOAuthTokenResponseDto>(tokenResponse.bodyAsText())

        // Fetch OSM user profile details (`/api/0.6/user/details.json`)
        val userDetailsResponse = httpClient.get("${environment.apiBaseUrl}/api/0.6/user/details.json") {
            header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
            header(HttpHeaders.Authorization, "Bearer ${tokenDto.accessToken}")
        }

        val profile = if (userDetailsResponse.status.isSuccess()) {
            val userWrapper = jsonParser.decodeFromString<OsmUserDetailsWrapperDto>(userDetailsResponse.bodyAsText())
            OsmUserProfile(
                osmUserId = userWrapper.user.id,
                displayName = userWrapper.user.displayName,
                avatarUrl = userWrapper.user.img?.href,
                environment = environment,
                accessToken = tokenDto.accessToken,
                scope = tokenDto.scope,
                authenticatedAt = clock.now()
            )
        } else {
            OsmUserProfile(
                osmUserId = 0L,
                displayName = "OSM Mapper",
                avatarUrl = null,
                environment = environment,
                accessToken = tokenDto.accessToken,
                scope = tokenDto.scope,
                authenticatedAt = clock.now()
            )
        }

        authStorage.saveProfile(profile)
        profile
    }
}
