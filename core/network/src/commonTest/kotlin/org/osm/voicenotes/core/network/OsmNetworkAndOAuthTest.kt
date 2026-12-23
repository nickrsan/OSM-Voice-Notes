package org.osm.voicenotes.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.osm.voicenotes.core.model.OsmElementType
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmOAuthClientIds
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.model.TagUploadTarget
import org.osm.voicenotes.core.platform.SecureAuthStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OsmNetworkAndOAuthTest {

    private class TestSecureAuthStorage : SecureAuthStorage {
        private val _currentProfile = MutableStateFlow<OsmUserProfile?>(null)
        override val currentProfile: StateFlow<OsmUserProfile?> = _currentProfile.asStateFlow()
        private val pendingVerifiers = mutableMapOf<String, Pair<String, OsmEnvironment>>()

        override suspend fun saveProfile(profile: OsmUserProfile) {
            _currentProfile.value = profile
        }

        override suspend fun clearProfile() {
            _currentProfile.value = null
        }

        override suspend fun savePendingPkceVerifier(
            state: String,
            codeVerifier: String,
            environment: OsmEnvironment
        ) {
            pendingVerifiers[state] = codeVerifier to environment
        }

        override suspend fun consumePendingPkceVerifier(state: String): Pair<String, OsmEnvironment>? =
            pendingVerifiers.remove(state)
    }

    @Test
    fun pkceGeneratorProducesRfc7636TestVectorChallenge() {
        // RFC 7636 Appendix B standard test vector:
        // verifier: "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        // expected S256 challenge: "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        val rfcVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val challenge = PkceGenerator.computeS256CodeChallenge(rfcVerifier)
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", challenge)
    }

    @Test
    fun fetchNearbyOpenNotesSendsRequiredUserAgentAndParsesGeoJsonFeatures() = runTest {
        var capturedUserAgent: String? = null
        var capturedBbox: String? = null

        val mockEngine = MockEngine { request ->
            capturedUserAgent = request.headers[HttpHeaders.UserAgent]
            capturedBbox = request.url.parameters["bbox"]
            respond(
                content = """
                    {
                      "type": "FeatureCollection",
                      "features": [
                        {
                          "type": "Feature",
                          "geometry": {
                            "type": "Point",
                            "coordinates": [-122.3322, 47.6063]
                          },
                          "properties": {
                            "id": 910203,
                            "status": "open",
                            "date_created": "2026-12-20 12:00:00 UTC",
                            "comments": [
                              {
                                "date": "2026-12-20 12:00:00 UTC",
                                "text": "Crosswalk button broken here",
                                "action": "opened"
                              }
                            ]
                          }
                        }
                      ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val apiClient = KtorOsmNotesApiClient(createOsmHttpClient(HttpClient(mockEngine)))
        val result = apiClient.fetchNearbyOpenNotes(
            latitude = 47.6062,
            longitude = -122.3321,
            radiusMeters = 150.0,
            environment = OsmEnvironment.SANDBOX
        )

        assertTrue(result.isSuccess)
        assertEquals(OsmEnvironment.OSM_USER_AGENT, capturedUserAgent)
        assertNotNull(capturedBbox)

        val notes = result.getOrThrow()
        assertEquals(1, notes.size)
        val note = notes.first()
        assertEquals(910203L, note.osmNoteId)
        assertEquals("Crosswalk button broken here", note.initialCommentText)
        assertTrue(note.distanceMeters < 30.0)
    }

    @Test
    fun createAndCommentOnNoteAttachBearerTokenAndParseNoteId() = runTest {
        var capturedAuthHeader: String? = null
        var capturedPath: String? = null

        val mockEngine = MockEngine { request ->
            capturedAuthHeader = request.headers[HttpHeaders.Authorization]
            capturedPath = request.url.encodedPath
            respond(
                content = """
                    {
                      "type": "Feature",
                      "geometry": { "type": "Point", "coordinates": [-122.3321, 47.6062] },
                      "properties": {
                        "id": 777888,
                        "status": "open",
                        "date_created": "2026-12-20 17:00:00 UTC",
                        "comments": []
                      }
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val apiClient = KtorOsmNotesApiClient(createOsmHttpClient(HttpClient(mockEngine)))
        val createResult = apiClient.createNote(
            latitude = 47.6062,
            longitude = -122.3321,
            text = "Missing street name sign #survey",
            accessToken = "osm_oauth_secret_token",
            environment = OsmEnvironment.SANDBOX
        )

        assertTrue(createResult.isSuccess)
        assertEquals(777888L, createResult.getOrThrow())
        assertEquals("Bearer osm_oauth_secret_token", capturedAuthHeader)
        assertEquals("/api/0.6/notes.json", capturedPath)

        val commentResult = apiClient.commentOnNote(
            osmNoteId = 777888L,
            text = "Confirmed still missing today",
            accessToken = "osm_oauth_secret_token",
            environment = OsmEnvironment.SANDBOX
        )
        assertTrue(commentResult.isSuccess)
        assertEquals("/api/0.6/notes/777888/comment.json", capturedPath)
    }

    @Test
    fun http401AndHttp429ClassifyUnauthorizedAndRetriableExceptions() = runTest {
        var nextStatus = HttpStatusCode.Unauthorized
        val mockEngine = MockEngine {
            respond(
                content = "Error",
                status = nextStatus
            )
        }
        val apiClient = KtorOsmNotesApiClient(createOsmHttpClient(HttpClient(mockEngine)))

        val unauthorizedResult = apiClient.createNote(
            latitude = 47.0,
            longitude = -122.0,
            text = "Test",
            accessToken = "expired"
        )
        val unauthorizedError = unauthorizedResult.exceptionOrNull() as? OsmApiException
        assertNotNull(unauthorizedError)
        assertTrue(unauthorizedError.isUnauthorized)

        nextStatus = HttpStatusCode.TooManyRequests
        val rateLimitedResult = apiClient.createNote(
            latitude = 47.0,
            longitude = -122.0,
            text = "Test",
            accessToken = "valid"
        )
        val rateLimitError = rateLimitedResult.exceptionOrNull() as? OsmApiException
        assertNotNull(rateLimitError)
        assertTrue(rateLimitError.isRetriable)
    }

    @Test
    fun osmAuthManagerExchangesPkceCodeAndPersistsUserProfile() = runTest {
        val authStorage = TestSecureAuthStorage()
        val mockEngine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> respond(
                    content = """
                        {
                          "access_token": "sandbox_access_token_abc",
                          "token_type": "Bearer",
                          "scope": "write_notes read_prefs"
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )

                "/api/0.6/user/details.json" -> respond(
                    content = """
                        {
                          "user": {
                            "id": 424242,
                            "display_name": "osm_cyclist",
                            "img": { "href": "https://master.apis.dev.openstreetmap.org/avatar.png" }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )

                else -> respond("Not found", HttpStatusCode.NotFound)
            }
        }

        val authManager = OsmAuthManager(
            httpClient = createOsmHttpClient(HttpClient(mockEngine)),
            authStorage = authStorage
        )

        val authUrl = Url(
            authManager.buildAuthorizationRequestUrl(
                clientId = "osm_client_id_dev",
                environment = OsmEnvironment.SANDBOX
            )
        )
        val state = requireNotNull(authUrl.parameters["state"])
        assertEquals("S256", authUrl.parameters["code_challenge_method"])

        val profileResult = authManager.handleAuthorizationCallback(
            code = "auth_code_xyz",
            state = state,
            clientIds = OsmOAuthClientIds(sandbox = "osm_client_id_dev", production = "osm_client_id_live")
        )

        assertTrue(profileResult.isSuccess)
        val profile = profileResult.getOrThrow()
        assertEquals(424242L, profile.osmUserId)
        assertEquals("osm_cyclist", profile.displayName)
        assertEquals("sandbox_access_token_abc", profile.accessToken)
        assertEquals(profile, authStorage.currentProfile.value)
    }

    /**
     * Starts a sign-in on [environment] and completes it, returning the URL and form of the token
     * request, or null if none was sent. Everything goes to a `MockEngine`.
     */
    private suspend fun exchangeCode(
        environment: OsmEnvironment,
        clientIds: OsmOAuthClientIds
    ): Pair<String, String>? {
        var tokenRequest: Pair<String, String>? = null
        val mockEngine = MockEngine { request ->
            if (request.url.encodedPath == "/oauth2/token") {
                tokenRequest = request.url.toString() to request.body.toByteArray().decodeToString()
                respond(
                    content = """{"access_token": "token", "scope": "write_notes"}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            } else {
                respond("Not found", HttpStatusCode.NotFound)
            }
        }
        val authManager = OsmAuthManager(
            httpClient = createOsmHttpClient(HttpClient(mockEngine)),
            authStorage = TestSecureAuthStorage()
        )
        val authUrl = Url(
            authManager.buildAuthorizationRequestUrl(clientId = "unused", environment = environment)
        )
        authManager.handleAuthorizationCallback(
            code = "code",
            state = requireNotNull(authUrl.parameters["state"]),
            clientIds = clientIds
        )
        return tokenRequest
    }

    @Test
    fun tokenExchangeUsesTheClientIdOfTheServerWhereSignInStarted() = runTest {
        val clientIds = OsmOAuthClientIds(sandbox = "sandbox_id", production = "production_id")

        val sandbox = requireNotNull(exchangeCode(OsmEnvironment.SANDBOX, clientIds))
        assertEquals(OsmEnvironment.SANDBOX.oauthTokenUrl, sandbox.first)
        assertTrue(sandbox.second.contains("client_id=sandbox_id"))

        val production = requireNotNull(exchangeCode(OsmEnvironment.PRODUCTION, clientIds))
        assertEquals(OsmEnvironment.PRODUCTION.oauthTokenUrl, production.first)
        assertTrue(production.second.contains("client_id=production_id"))
    }

    @Test
    fun noTokenIsRequestedWithoutAClientIdForThatServer() = runTest {
        val onlySandbox = OsmOAuthClientIds(sandbox = "sandbox_id")

        assertEquals(null, exchangeCode(OsmEnvironment.PRODUCTION, onlySandbox))
    }

    @Test
    fun fetchNearbyElementsAndUploadTagChangesetSupportsNewNodeAndExistingWayAndRelation() = runTest {
        val requestPaths = mutableListOf<String>()
        val requestBodies = mutableListOf<String>()

        val mockEngine = MockEngine { request ->
            requestPaths.add(request.url.encodedPath)
            val bodyText = request.body.toByteArray().decodeToString()
            requestBodies.add(bodyText)

            when (request.url.encodedPath) {
                "/api/0.6/map.json" -> respond(
                    content = """
                        {
                          "version": "0.6",
                          "elements": [
                            { "type": "node", "id": 101, "version": 1, "lat": 47.6062, "lon": -122.3321 },
                            { "type": "node", "id": 102, "version": 1, "lat": 47.6064, "lon": -122.3323 },
                            {
                              "type": "node",
                              "id": 202,
                              "version": 3,
                              "lat": 47.60625,
                              "lon": -122.33215,
                              "tags": { "amenity": "bench", "material": "wood" }
                            },
                            {
                              "type": "way",
                              "id": 303,
                              "version": 5,
                              "nodes": [101, 102],
                              "tags": { "highway": "footway", "name": "Pine Walk" }
                            },
                            {
                              "type": "relation",
                              "id": 404,
                              "version": 2,
                              "members": [
                                { "type": "way", "ref": 303, "role": "outer" },
                                { "type": "node", "ref": 101, "role": "stop" }
                              ],
                              "tags": { "type": "route", "route": "foot", "name": "City Trail" }
                            }
                          ]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )

                "/api/0.6/changeset/create" -> respond(
                    content = "990011",
                    status = HttpStatusCode.OK
                )

                "/api/0.6/node/create" -> respond(
                    content = "555666",
                    status = HttpStatusCode.OK
                )

                "/api/0.6/way/303" -> respond(
                    content = "6",
                    status = HttpStatusCode.OK
                )

                "/api/0.6/changeset/990011/close" -> respond(
                    content = "",
                    status = HttpStatusCode.OK
                )

                else -> respond("Unexpected ${request.url.encodedPath}", HttpStatusCode.NotFound)
            }
        }

        val elementClient = KtorOsmElementApiClient(createOsmHttpClient(HttpClient(mockEngine)))
        val nearbyResult = elementClient.fetchNearbyElements(
            latitude = 47.6062,
            longitude = -122.3321,
            radiusMeters = 60.0,
            environment = OsmEnvironment.SANDBOX
        )
        assertTrue(nearbyResult.isSuccess)
        val elements = nearbyResult.getOrThrow()
        // Untagged geometry-only vertex nodes (101, 102) must be filtered out, leaving 202 (Node), 303 (Way), 404 (Relation)
        assertEquals(3, elements.size)
        assertTrue(elements.any { it.elementType == OsmElementType.NODE && it.elementId == 202L })
        val wayElement = elements.first { it.elementType == OsmElementType.WAY && it.elementId == 303L }
        assertEquals(listOf(101L, 102L), wayElement.nodeIds)
        val relationElement = elements.first { it.elementType == OsmElementType.RELATION && it.elementId == 404L }
        assertEquals(2, relationElement.members.size)

        // 1. Test creating a new point (Node)
        val newNodeUpload = elementClient.uploadTagChangeset(
            target = TagUploadTarget.CreateNewNode(latitude = 47.6062, longitude = -122.3321),
            tagsToApply = mapOf("amenity" to "bench", "backrest" to "yes"),
            changesetComment = "Add bench from voice note",
            accessToken = "osm_write_api_token",
            environment = OsmEnvironment.SANDBOX
        )
        assertTrue(newNodeUpload.isSuccess)
        assertEquals(555666L, newNodeUpload.getOrThrow().elementId)
        assertEquals(OsmElementType.NODE, newNodeUpload.getOrThrow().elementType)

        // 2. Test attaching tags to an existing Way while preserving <nd ref="..."/> and existing tags
        val updateWayUpload = elementClient.uploadTagChangeset(
            target = TagUploadTarget.AttachToExistingElement(wayElement),
            tagsToApply = mapOf("surface" to "asphalt", "lit" to "no"),
            changesetComment = "Add surface and lighting tags to Pine Walk",
            accessToken = "osm_write_api_token",
            environment = OsmEnvironment.SANDBOX
        )
        assertTrue(updateWayUpload.isSuccess)
        val wayResult = updateWayUpload.getOrThrow()
        assertEquals(303L, wayResult.elementId)
        assertEquals(6, wayResult.newVersion)
        assertEquals("footway", wayResult.appliedTags["highway"])
        assertEquals("asphalt", wayResult.appliedTags["surface"])
        assertEquals("no", wayResult.appliedTags["lit"])
        assertTrue(requestBodies.any { it.contains("""<nd ref="101"/><nd ref="102"/>""") })
    }
}
