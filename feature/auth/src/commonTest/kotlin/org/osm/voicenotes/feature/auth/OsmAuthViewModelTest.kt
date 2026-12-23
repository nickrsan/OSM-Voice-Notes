package org.osm.voicenotes.feature.auth

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmOAuthClientIds
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.testing.FakeOsmOAuthClient
import org.osm.voicenotes.core.testing.FakeSecureAuthStorage
import org.osm.voicenotes.core.testing.FakeSettingsStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OsmAuthViewModelTest {

    @Test
    fun startOAuthLoginCallbackAndLogoutUpdateAuthStateAndStorage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val oauthClient = FakeOsmOAuthClient()
        val authStorage = FakeSecureAuthStorage()
        val settingsStorage = FakeSettingsStorage()

        val viewModel = OsmAuthViewModel(
            oauthClient = oauthClient,
            authStorage = authStorage,
            settingsStorage = settingsStorage,
            oauthClientIds = OsmOAuthClientIds(sandbox = "sandbox_id", production = "production_id"),
            scope = TestScope(dispatcher)
        )
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isAuthenticated)
        assertEquals(OsmEnvironment.SANDBOX, viewModel.uiState.value.activeEnvironment)

        viewModel.startOAuthLogin()
        advanceUntilIdle()
        val pendingUrl = viewModel.uiState.value.pendingAuthorizationUrl
        assertNotNull(pendingUrl)
        assertTrue(pendingUrl.contains("code_challenge_method=S256"))

        viewModel.onOAuthRedirectReceived(code = "sample_code", state = "sample_state")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isAuthenticated)
        assertEquals("mapper_jane", viewModel.uiState.value.currentProfile?.displayName)

        viewModel.selectEnvironment(OsmEnvironment.PRODUCTION)
        advanceUntilIdle()
        assertEquals(OsmEnvironment.PRODUCTION, viewModel.uiState.value.activeEnvironment)

        viewModel.logout()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isAuthenticated)
        assertNull(authStorage.currentProfile.value)
    }

    @Test
    fun aSignInCountsOnlyOnTheServerThatIssuedIt() = runTest {
        val sandboxProfile = OsmUserProfile(
            osmUserId = 7L,
            displayName = "mapper_alex",
            environment = OsmEnvironment.SANDBOX,
            accessToken = "sandbox_token",
            authenticatedAt = Instant.fromEpochMilliseconds(1_735_300_000_000L)
        )
        val authStorage = FakeSecureAuthStorage(initialProfile = sandboxProfile)
        val viewModel = OsmAuthViewModel(
            oauthClient = FakeOsmOAuthClient(),
            authStorage = authStorage,
            settingsStorage = FakeSettingsStorage(),
            scope = TestScope(StandardTestDispatcher(testScheduler))
        )
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isAuthenticated)

        viewModel.selectEnvironment(OsmEnvironment.PRODUCTION)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isAuthenticated)
        assertNull(viewModel.uiState.value.signedInProfile)
        // Switching is not signing out: the sign-in stays until another one replaces it.
        assertEquals(sandboxProfile, authStorage.currentProfile.value)

        viewModel.selectEnvironment(OsmEnvironment.SANDBOX)
        advanceUntilIdle()
        assertEquals(sandboxProfile, viewModel.uiState.value.signedInProfile)
    }

    @Test
    fun eachServerSignsInWithItsOwnClientId() = runTest {
        val viewModel = OsmAuthViewModel(
            oauthClient = FakeOsmOAuthClient(),
            authStorage = FakeSecureAuthStorage(),
            settingsStorage = FakeSettingsStorage(),
            oauthClientIds = OsmOAuthClientIds(sandbox = "sandbox_id", production = "production_id"),
            scope = TestScope(StandardTestDispatcher(testScheduler))
        )
        advanceUntilIdle()

        viewModel.startOAuthLogin()
        advanceUntilIdle()
        val sandboxUrl = requireNotNull(viewModel.uiState.value.pendingAuthorizationUrl)
        assertTrue(sandboxUrl.startsWith(OsmEnvironment.SANDBOX.oauthAuthorizeUrl))
        assertTrue(sandboxUrl.contains("client_id=sandbox_id&"))

        viewModel.selectEnvironment(OsmEnvironment.PRODUCTION)
        advanceUntilIdle()
        viewModel.startOAuthLogin()
        advanceUntilIdle()
        val productionUrl = requireNotNull(viewModel.uiState.value.pendingAuthorizationUrl)
        assertTrue(productionUrl.startsWith(OsmEnvironment.PRODUCTION.oauthAuthorizeUrl))
        assertTrue(productionUrl.contains("client_id=production_id&"))
    }

    @Test
    fun signInWithoutAClientIdExplainsInsteadOfOpeningTheBrowser() = runTest {
        val viewModel = OsmAuthViewModel(
            oauthClient = FakeOsmOAuthClient(),
            authStorage = FakeSecureAuthStorage(),
            settingsStorage = FakeSettingsStorage(),
            oauthClientIds = OsmOAuthClientIds(production = "production_id"),
            scope = TestScope(StandardTestDispatcher(testScheduler))
        )
        advanceUntilIdle()

        viewModel.startOAuthLogin()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingAuthorizationUrl)
        assertFalse(viewModel.uiState.value.isAuthenticating)
        val error = assertNotNull(viewModel.uiState.value.errorMessage)
        assertTrue(error.contains(OsmEnvironment.SANDBOX.displayName))

        // The message is about the Sandbox, so it goes away with a change of server.
        viewModel.selectEnvironment(OsmEnvironment.PRODUCTION)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.errorMessage)
    }
}
