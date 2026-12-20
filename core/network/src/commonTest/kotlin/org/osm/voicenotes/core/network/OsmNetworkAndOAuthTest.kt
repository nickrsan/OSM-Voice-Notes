package org.osm.voicenotes.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmUserProfile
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
            clientId = "osm_client_id_dev"
        )

        assertTrue(profileResult.isSuccess)
        val profile = profileResult.getOrThrow()
        assertEquals(424242L, profile.osmUserId)
        assertEquals("osm_cyclist", profile.displayName)
        assertEquals("sandbox_access_token_abc", profile.accessToken)
        assertEquals(profile, authStorage.currentProfile.value)
    }
}
