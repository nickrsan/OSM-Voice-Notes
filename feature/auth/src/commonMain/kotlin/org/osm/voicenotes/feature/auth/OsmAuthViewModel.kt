package org.osm.voicenotes.feature.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.model.OsmUserProfile
import org.osm.voicenotes.core.network.OsmOAuthClient
import org.osm.voicenotes.core.platform.SecureAuthStorage
import org.osm.voicenotes.core.platform.SettingsStorage

/**
 * UI state for the OpenStreetMap Account & OAuth 2.0 Login screen (`OsmAccountScreen`).
 */
data class OsmAuthUiState(
    val currentProfile: OsmUserProfile? = null,
    val activeEnvironment: OsmEnvironment = OsmEnvironment.SANDBOX,
    val isAuthenticating: Boolean = false,
    val pendingAuthorizationUrl: String? = null,
    val errorMessage: String? = null
) {
    val isAuthenticated: Boolean
        get() = currentProfile != null && currentProfile.accessToken.isNotBlank()
}

/**
 * ViewModel managing OpenStreetMap OAuth 2.0 PKCE authentication, Sandbox/Production
 * environment selection, and account logout.
 */
class OsmAuthViewModel(
    private val oauthClient: OsmOAuthClient,
    private val authStorage: SecureAuthStorage,
    private val settingsStorage: SettingsStorage,
    private val oauthClientId: String = DEFAULT_SANDBOX_CLIENT_ID,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _uiState = MutableStateFlow(
        OsmAuthUiState(
            currentProfile = authStorage.currentProfile.value,
            activeEnvironment = settingsStorage.settings.value.osmEnvironment
        )
    )
    val uiState: StateFlow<OsmAuthUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            combine(
                authStorage.currentProfile,
                settingsStorage.settings
            ) { profile, settings ->
                profile to settings.osmEnvironment
            }.collect { (profile, env) ->
                _uiState.value = _uiState.value.copy(
                    currentProfile = profile,
                    activeEnvironment = env
                )
            }
        }
    }

    /**
     * Generates a fresh PKCE `S256` authorization URL for the active [OsmEnvironment]
     * so the host platform can open a Custom Tab / `ASWebAuthenticationSession`.
     */
    fun startOAuthLogin() {
        scope.launch {
            val env = _uiState.value.activeEnvironment
            val authUrl = oauthClient.buildAuthorizationRequestUrl(
                clientId = oauthClientId,
                redirectUri = OsmEnvironment.DEFAULT_OAUTH_REDIRECT_URI,
                environment = env
            )
            _uiState.value = _uiState.value.copy(
                isAuthenticating = true,
                pendingAuthorizationUrl = authUrl,
                errorMessage = null
            )
        }
    }

    /**
     * Completes the OAuth 2.0 PKCE code exchange when `osmvoicenotes://oauth/callback?code=...&state=...` is received.
     */
    fun onOAuthRedirectReceived(code: String, state: String) {
        scope.launch {
            _uiState.value = _uiState.value.copy(
                isAuthenticating = true,
                pendingAuthorizationUrl = null,
                errorMessage = null
            )
            val result = oauthClient.handleAuthorizationCallback(
                code = code,
                state = state,
                clientId = oauthClientId,
                redirectUri = OsmEnvironment.DEFAULT_OAUTH_REDIRECT_URI
            )
            result.fold(
                onSuccess = { profile ->
                    _uiState.value = _uiState.value.copy(
                        currentProfile = profile,
                        isAuthenticating = false,
                        errorMessage = null
                    )
                },
                onFailure = { error ->
                    _uiState.value = _uiState.value.copy(
                        isAuthenticating = false,
                        errorMessage = error.message ?: "OpenStreetMap OAuth 2.0 authentication failed"
                    )
                }
            )
        }
    }

    fun consumePendingAuthorizationUrl() {
        _uiState.value = _uiState.value.copy(pendingAuthorizationUrl = null)
    }

    fun selectEnvironment(environment: OsmEnvironment) {
        scope.launch {
            settingsStorage.updateSettings { it.copy(osmEnvironment = environment) }
        }
    }

    fun logout() {
        scope.launch {
            authStorage.clearProfile()
            _uiState.value = _uiState.value.copy(
                currentProfile = null,
                isAuthenticating = false,
                pendingAuthorizationUrl = null,
                errorMessage = null
            )
        }
    }

    companion object {
        const val DEFAULT_SANDBOX_CLIENT_ID = "osm_voice_notes_kmp_sandbox_client"
    }
}
