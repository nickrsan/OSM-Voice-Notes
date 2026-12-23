package org.osm.voicenotes.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmOAuthClientIds
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.platform.AppLog
import org.osm.voicenotes.core.platform.DiagnosticLogSink
import org.osm.voicenotes.core.platform.LogEntry
import org.osm.voicenotes.core.platform.LogLevel
import org.osm.voicenotes.core.platform.SecureAuthStorage
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OsmRequestLoggingTest {

    private val entries = mutableListOf<LogEntry>()

    private val loggedText: String
        get() = entries.joinToString("\n") { it.message }

    @BeforeTest
    fun captureLog() {
        AppLog.install(object : DiagnosticLogSink {
            override fun write(entry: LogEntry) {
                entries.add(entry)
            }
        })
    }

    @AfterTest
    fun detachLog() {
        AppLog.reset()
    }

    private class MemoryAuthStorage : SecureAuthStorage {
        override val currentProfile: StateFlow<OsmUserProfile?> = MutableStateFlow(null)
        private val pendingVerifiers = mutableMapOf<String, Pair<String, OsmEnvironment>>()

        override suspend fun saveProfile(profile: OsmUserProfile) = Unit
        override suspend fun clearProfile() = Unit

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

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    @Test
    fun logsMethodPathAndStatusWithoutQueryOrHeaders() = runTest {
        val engine = MockEngine { respond("Server error", HttpStatusCode.InternalServerError) }
        val client = KtorOsmNotesApiClient(createOsmHttpClient(HttpClient(engine)))

        client.createNote(
            latitude = 47.6062,
            longitude = -122.3321,
            text = "secret observation",
            accessToken = "token-1234567890",
            environment = OsmEnvironment.SANDBOX
        )

        val httpEntry = entries.first { it.tag == "Http" }
        assertTrue(httpEntry.level == LogLevel.WARN)
        assertContains(httpEntry.message, "POST master.apis.dev.openstreetmap.org/api/0.6/notes.json -> 500")
        assertFalse("47.6062" in loggedText)
        assertFalse("observation" in loggedText)
        assertFalse("token-1234567890" in loggedText)
    }

    @Test
    fun logsTransportFailuresWithoutTheQueryString() = runTest {
        val engine = MockEngine { request -> throw IllegalStateException("Cannot reach ${request.url}") }
        val client = KtorOsmNotesApiClient(createOsmHttpClient(HttpClient(engine)))

        client.fetchNearbyOpenNotes(
            latitude = 47.6062,
            longitude = -122.3321,
            radiusMeters = 150.0,
            environment = OsmEnvironment.SANDBOX
        )

        assertContains(loggedText, "GET master.apis.dev.openstreetmap.org/api/0.6/notes.json failed")
        assertContains(loggedText, "Nearby notes request failed")
        assertFalse("47.60" in loggedText)
        assertFalse("-122.33" in loggedText)
    }

    @Test
    fun cancelledRequestsAreNotLoggedAsFailures() = runTest {
        val requestStarted = CompletableDeferred<Unit>()
        val engine = MockEngine {
            requestStarted.complete(Unit)
            awaitCancellation()
        }
        val client = KtorOsmNotesApiClient(createOsmHttpClient(HttpClient(engine)))

        val request = launch {
            client.fetchNearbyOpenNotes(
                latitude = 47.6062,
                longitude = -122.3321,
                radiusMeters = 150.0,
                environment = OsmEnvironment.SANDBOX
            )
        }
        requestStarted.await()
        request.cancelAndJoin()

        assertFalse("failed" in loggedText, loggedText)
    }

    @Test
    fun signInNeverLogsCodeStateOrAccessToken() = runTest {
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/oauth2/token" -> respond(
                    content = """{"access_token":"sandbox_access_token_abc","token_type":"Bearer"}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders()
                )

                else -> respond(
                    content = """{"user":{"id":1,"display_name":"mapper"}}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders()
                )
            }
        }
        val authManager = OsmAuthManager(
            httpClient = createOsmHttpClient(HttpClient(engine)),
            authStorage = MemoryAuthStorage()
        )
        val authUrl = Url(
            authManager.buildAuthorizationRequestUrl(
                clientId = "client",
                environment = OsmEnvironment.SANDBOX
            )
        )
        val state = requireNotNull(authUrl.parameters["state"])

        val result = authManager.handleAuthorizationCallback(
            code = "auth_code_xyz_123",
            state = state,
            clientIds = OsmOAuthClientIds(sandbox = "client")
        )

        assertTrue(result.isSuccess)
        assertContains(loggedText, "Sign-in completed")
        assertFalse("auth_code_xyz_123" in loggedText)
        assertFalse(state in loggedText)
        assertFalse("sandbox_access_token_abc" in loggedText)
    }
}
