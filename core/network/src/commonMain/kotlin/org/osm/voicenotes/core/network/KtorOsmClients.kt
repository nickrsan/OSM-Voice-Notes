package org.osm.voicenotes.core.network

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.URLBuilder
import io.ktor.http.contentType
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.Clock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.osm.voicenotes.core.model.GeoLocation
import org.osm.voicenotes.core.model.NearbyOsmElement
import org.osm.voicenotes.core.model.NearbyOsmNote
import org.osm.voicenotes.core.model.OsmElementType
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmOAuthClientIds
import org.osm.voicenotes.core.model.OsmRelationMember
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.TagChangesetUploadResult
import org.osm.voicenotes.core.model.TagUploadTarget
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.SecureAuthStorage
import kotlin.math.PI
import kotlin.math.cos

/**
 * Writes one diagnostic log line per HTTP exchange: method, host, path and status only.
 * Query strings (bounding boxes, coordinates, note text), headers and bodies are never logged.
 */
private val OsmRequestLogging = createClientPlugin("OsmRequestLogging") {
    on(Send) { request ->
        val target = "${request.method.value} ${request.url.host}${request.url.encodedPath}"
        try {
            val call = proceed(request)
            val status = call.response.status
            if (status.isSuccess()) {
                AppLog.info("Http", "$target -> ${status.value}")
            } else {
                AppLog.warn("Http", "$target -> ${status.value}")
            }
            call
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            AppLog.warn("Http", "$target failed", error)
            throw error
        }
    }
}

/**
 * Logs a failed API call. A cancelled call is not a failure: screens cancel their requests
 * when the user moves on, and those would bury real errors in the log.
 */
private fun warnUnlessCancelled(tag: String, message: String, error: Throwable) {
    if (error !is CancellationException) AppLog.warn(tag, message, error)
}

/**
 * Creates a configured Ktor [HttpClient] with kotlinx.serialization JSON support
 * and privacy-preserving request logging.
 */
fun createOsmHttpClient(baseClient: HttpClient = HttpClient()): HttpClient {
    return baseClient.config {
        install(OsmRequestLogging)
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

@Serializable
internal data class OsmMapResponseDto(
    val version: String = "0.6",
    val elements: List<OsmMapElementDto> = emptyList()
)

@Serializable
internal data class OsmMapElementDto(
    val type: String,
    val id: Long,
    val version: Int = 1,
    val lat: Double? = null,
    val lon: Double? = null,
    val nodes: List<Long> = emptyList(),
    val members: List<OsmMapRelationMemberDto> = emptyList(),
    val tags: Map<String, String> = emptyMap()
)

@Serializable
internal data class OsmMapRelationMemberDto(
    val type: String,
    val ref: Long,
    val role: String = ""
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
    }.onFailure { warnUnlessCancelled("OsmApi", "Nearby notes request failed", it) }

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
    }.onFailure { warnUnlessCancelled("OsmApi", "Create note failed", it) }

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
    }.onFailure { warnUnlessCancelled("OsmApi", "Comment on note #$osmNoteId failed", it) }

    internal data class BoundingBox(
        val minLon: Double,
        val minLat: Double,
        val maxLon: Double,
        val maxLat: Double
    ) {
        fun toBboxParam(): String = "$minLon,$minLat,$maxLon,$maxLat"
    }

    internal companion object {
        fun computeBoundingBox(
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
        AppLog.info("OAuth", "Sign-in started for ${environment.name}")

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
        clientIds: OsmOAuthClientIds,
        redirectUri: String
    ): Result<OsmUserProfile> = runCatching {
        AppLog.info("OAuth", "Redirect received from the browser")
        val (codeVerifier, environment) = authStorage.consumePendingPkceVerifier(state)
            ?: throw IllegalStateException("OAuth state mismatch or expired PKCE session")

        // The ID has to belong to the server that issued the code, which the pending session records.
        val clientId = clientIds.forEnvironment(environment)
        check(clientId.isNotBlank()) { "This build has no OAuth client ID for ${environment.name}" }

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
        AppLog.info("OAuth", "Sign-in completed for ${environment.name}")
        profile
    }.onFailure { warnUnlessCancelled("OAuth", "Sign-in failed", it) }
}

/**
 * Ktor implementation of [OsmElementApiClient] for querying nearby OpenStreetMap objects
 * (`Node`, `Way`, `Relation` via `GET /api/0.6/map.json`) and uploading tag suggestions
 * via OpenStreetMap API v0.6 Changesets (`PUT /api/0.6/changeset/create`, `node/create`,
 * `{node|way|relation}/{id}`, and `changeset/{id}/close`).
 */
class KtorOsmElementApiClient(
    private val httpClient: HttpClient = createOsmHttpClient()
) : OsmElementApiClient {

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    override suspend fun fetchNearbyElements(
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        environment: OsmEnvironment
    ): Result<List<NearbyOsmElement>> = runCatching {
        val bbox = KtorOsmNotesApiClient.computeBoundingBox(latitude, longitude, radiusMeters)
        val response = httpClient.get("${environment.apiBaseUrl}/api/0.6/map.json") {
            header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            parameter("bbox", bbox.toBboxParam())
        }

        if (!response.status.isSuccess()) {
            throw OsmApiException(
                httpStatusCode = response.status.value,
                message = "OSM map query failed with HTTP ${response.status.value}: ${response.bodyAsText()}"
            )
        }

        val mapDto = jsonParser.decodeFromString<OsmMapResponseDto>(response.bodyAsText())
        val nodeCoordinatesById = mapDto.elements
            .filter { it.type.equals("node", ignoreCase = true) && it.lat != null && it.lon != null }
            .associate { it.id to (requireNotNull(it.lat) to requireNotNull(it.lon)) }

        val wayVertexNodeIds = mapDto.elements
            .filter { it.type.equals("way", ignoreCase = true) }
            .flatMap { it.nodes }
            .toSet()

        mapDto.elements.mapNotNull { dto ->
            val elementType = when (dto.type.lowercase()) {
                "node" -> OsmElementType.NODE
                "way" -> OsmElementType.WAY
                "relation" -> OsmElementType.RELATION
                else -> return@mapNotNull null
            }

            // Skip untagged geometry-only vertex nodes that belong to a Way
            if (elementType == OsmElementType.NODE && dto.tags.isEmpty() && dto.id in wayVertexNodeIds) {
                return@mapNotNull null
            }

            val (centerLat, centerLon) = when (elementType) {
                OsmElementType.NODE -> {
                    val lat = dto.lat ?: latitude
                    val lon = dto.lon ?: longitude
                    lat to lon
                }
                OsmElementType.WAY -> {
                    val coords = dto.nodes.mapNotNull { nodeCoordinatesById[it] }
                    if (coords.isNotEmpty()) {
                        coords.map { it.first }.average() to coords.map { it.second }.average()
                    } else {
                        latitude to longitude
                    }
                }
                OsmElementType.RELATION -> {
                    val memberNodeCoords = dto.members
                        .filter { it.type.equals("node", ignoreCase = true) }
                        .mapNotNull { nodeCoordinatesById[it.ref] }
                    if (memberNodeCoords.isNotEmpty()) {
                        memberNodeCoords.map { it.first }.average() to memberNodeCoords.map { it.second }.average()
                    } else {
                        latitude to longitude
                    }
                }
            }

            val distance = GeoLocation.distanceMetersBetween(
                lat1 = latitude,
                lon1 = longitude,
                lat2 = centerLat,
                lon2 = centerLon
            )

            val relationMembers = dto.members.mapNotNull { m ->
                val memberType = when (m.type.lowercase()) {
                    "node" -> OsmElementType.NODE
                    "way" -> OsmElementType.WAY
                    "relation" -> OsmElementType.RELATION
                    else -> return@mapNotNull null
                }
                OsmRelationMember(type = memberType, ref = m.ref, role = m.role)
            }

            NearbyOsmElement(
                elementId = dto.id,
                elementType = elementType,
                version = dto.version,
                centerLatitude = centerLat,
                centerLongitude = centerLon,
                distanceMeters = distance,
                existingTags = dto.tags,
                nodeIds = dto.nodes,
                members = relationMembers
            )
        }.sortedBy { it.distanceMeters }
    }.onFailure { warnUnlessCancelled("OsmApi", "Nearby map objects request failed", it) }

    override suspend fun uploadTagChangeset(
        target: TagUploadTarget,
        tagsToApply: Map<String, String>,
        changesetComment: String,
        accessToken: String,
        environment: OsmEnvironment
    ): Result<TagChangesetUploadResult> = runCatching {
        if (accessToken.isBlank()) {
            throw OsmApiException(
                httpStatusCode = 401,
                message = "OpenStreetMap OAuth2 access token with write_api scope is required to upload tags."
            )
        }
        require(tagsToApply.isNotEmpty()) { "At least one OpenStreetMap key=value tag must be selected." }

        // 1. Open Changeset (`PUT /api/0.6/changeset/create`)
        val changesetXml = buildChangesetCreateXml(changesetComment)
        val createChangesetResponse = httpClient.put("${environment.apiBaseUrl}/api/0.6/changeset/create") {
            header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            contentType(ContentType.Text.Xml)
            setBody(changesetXml)
        }
        if (!createChangesetResponse.status.isSuccess()) {
            throw OsmApiException(
                httpStatusCode = createChangesetResponse.status.value,
                message = "Failed to open OSM changeset (HTTP ${createChangesetResponse.status.value}): ${createChangesetResponse.bodyAsText()}"
            )
        }
        val changesetId = createChangesetResponse.bodyAsText().trim().toLongOrNull()
            ?: throw IllegalStateException("OSM changeset/create did not return a numeric changeset ID")

        // 2. Create New Node OR Update Existing Node/Way/Relation
        val uploadResult = when (target) {
            is TagUploadTarget.CreateNewNode -> {
                val nodeCreateXml = buildNewNodeXml(
                    changesetId = changesetId,
                    latitude = target.latitude,
                    longitude = target.longitude,
                    tags = tagsToApply
                )
                val nodeResp = httpClient.put("${environment.apiBaseUrl}/api/0.6/node/create") {
                    header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
                    header(HttpHeaders.Authorization, "Bearer $accessToken")
                    contentType(ContentType.Text.Xml)
                    setBody(nodeCreateXml)
                }
                if (!nodeResp.status.isSuccess()) {
                    throw OsmApiException(
                        httpStatusCode = nodeResp.status.value,
                        message = "Failed to create new OSM node (HTTP ${nodeResp.status.value}): ${nodeResp.bodyAsText()}"
                    )
                }
                val createdNodeId = nodeResp.bodyAsText().trim().toLongOrNull()
                    ?: throw IllegalStateException("OSM node/create did not return a numeric node ID")
                TagChangesetUploadResult(
                    changesetId = changesetId,
                    elementType = OsmElementType.NODE,
                    elementId = createdNodeId,
                    newVersion = 1,
                    appliedTags = tagsToApply
                )
            }

            is TagUploadTarget.AttachToExistingElement -> {
                val element = target.element
                val mergedTags = LinkedHashMap<String, String>().apply {
                    putAll(element.existingTags)
                    putAll(tagsToApply)
                }
                val elementXml = buildExistingElementUpdateXml(
                    changesetId = changesetId,
                    element = element,
                    mergedTags = mergedTags
                )
                val updateUrl = "${environment.apiBaseUrl}/api/0.6/${element.elementType.osmApiPathSegment}/${element.elementId}"
                val updateResp = httpClient.put(updateUrl) {
                    header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
                    header(HttpHeaders.Authorization, "Bearer $accessToken")
                    contentType(ContentType.Text.Xml)
                    setBody(elementXml)
                }
                if (!updateResp.status.isSuccess()) {
                    throw OsmApiException(
                        httpStatusCode = updateResp.status.value,
                        message = "Failed to update OSM ${element.elementType.osmApiPathSegment} #${element.elementId} (HTTP ${updateResp.status.value}): ${updateResp.bodyAsText()}"
                    )
                }
                val newVersion = updateResp.bodyAsText().trim().toIntOrNull() ?: (element.version + 1)
                TagChangesetUploadResult(
                    changesetId = changesetId,
                    elementType = element.elementType,
                    elementId = element.elementId,
                    newVersion = newVersion,
                    appliedTags = mergedTags
                )
            }
        }

        // 3. Close Changeset (`PUT /api/0.6/changeset/{id}/close`)
        httpClient.put("${environment.apiBaseUrl}/api/0.6/changeset/$changesetId/close") {
            header(HttpHeaders.UserAgent, OsmEnvironment.OSM_USER_AGENT)
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }

        AppLog.info("OsmApi", "Tag changeset #$changesetId uploaded")
        uploadResult
    }.onFailure { warnUnlessCancelled("OsmApi", "Tag upload failed", it) }

    internal companion object {
        fun escapeXmlAttribute(raw: String): String =
            raw.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")

        fun buildChangesetCreateXml(comment: String): String = buildString {
            append("<osm><changeset>")
            append("""<tag k="created_by" v="${escapeXmlAttribute(OsmEnvironment.OSM_USER_AGENT)}"/>""")
            append("""<tag k="comment" v="${escapeXmlAttribute(comment.ifBlank { "Add tags from OpenStreetMap Voice Note" })}"/>""")
            append("</changeset></osm>")
        }

        fun buildNewNodeXml(
            changesetId: Long,
            latitude: Double,
            longitude: Double,
            tags: Map<String, String>
        ): String = buildString {
            append("""<osm><node changeset="$changesetId" lat="$latitude" lon="$longitude">""")
            tags.forEach { (k, v) ->
                append("""<tag k="${escapeXmlAttribute(k)}" v="${escapeXmlAttribute(v)}"/>""")
            }
            append("</node></osm>")
        }

        fun buildExistingElementUpdateXml(
            changesetId: Long,
            element: NearbyOsmElement,
            mergedTags: Map<String, String>
        ): String = buildString {
            append("<osm>")
            when (element.elementType) {
                OsmElementType.NODE -> {
                    append(
                        """<node id="${element.elementId}" changeset="$changesetId" version="${element.version}" lat="${element.centerLatitude}" lon="${element.centerLongitude}">"""
                    )
                    mergedTags.forEach { (k, v) ->
                        append("""<tag k="${escapeXmlAttribute(k)}" v="${escapeXmlAttribute(v)}"/>""")
                    }
                    append("</node>")
                }

                OsmElementType.WAY -> {
                    append(
                        """<way id="${element.elementId}" changeset="$changesetId" version="${element.version}">"""
                    )
                    element.nodeIds.forEach { ndRef ->
                        append("""<nd ref="$ndRef"/>""")
                    }
                    mergedTags.forEach { (k, v) ->
                        append("""<tag k="${escapeXmlAttribute(k)}" v="${escapeXmlAttribute(v)}"/>""")
                    }
                    append("</way>")
                }

                OsmElementType.RELATION -> {
                    append(
                        """<relation id="${element.elementId}" changeset="$changesetId" version="${element.version}">"""
                    )
                    element.members.forEach { member ->
                        append(
                            """<member type="${member.type.osmApiPathSegment}" ref="${member.ref}" role="${escapeXmlAttribute(member.role)}"/>"""
                        )
                    }
                    mergedTags.forEach { (k, v) ->
                        append("""<tag k="${escapeXmlAttribute(k)}" v="${escapeXmlAttribute(v)}"/>""")
                    }
                    append("</relation>")
                }
            }
            append("</osm>")
        }
    }
}
