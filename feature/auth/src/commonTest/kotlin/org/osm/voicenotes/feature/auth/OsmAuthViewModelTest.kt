package org.osm.voicenotes.feature.auth

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.osm.voicenotes.core.model.OsmEnvironment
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
}
