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
import org.osm.voicenotes.core.model.OsmOAuthClientIds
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
    /**
     * The stored sign-in, if it can be used on the selected server. Only one is stored at a time,
     * so after switching servers this is null until the user signs in again (or switches back).
     */
    val signedInProfile: OsmUserProfile?
        get() = currentProfile?.takeIf { it.accessTokenFor(activeEnvironment) != null }

    val isAuthenticated: Boolean
        get() = signedInProfile != null
}

/**
 * ViewModel managing OpenStreetMap OAuth 2.0 PKCE authentication, Sandbox/Production
 * environment selection, and account logout.
 */
class OsmAuthViewModel(
    private val oauthClient: OsmOAuthClient,
    private val authStorage: SecureAuthStorage,
    private val settingsStorage: SettingsStorage,
    private val oauthClientIds: OsmOAuthClientIds = OsmOAuthClientIds(),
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
                val previous = _uiState.value
                _uiState.value = previous.copy(
                    currentProfile = profile,
                    activeEnvironment = env,
                    // An error about one server says nothing about the other one.
                    errorMessage = previous.errorMessage.takeIf { previous.activeEnvironment == env }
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
            val clientId = oauthClientIds.forEnvironment(env)
            if (clientId.isBlank()) {
                // Opening the browser would only show an OpenStreetMap error page.
                _uiState.value = _uiState.value.copy(
                    errorMessage = "This build of the app is not set up for signing in to ${env.displayName}."
                )
                return@launch
            }
            val authUrl = oauthClient.buildAuthorizationRequestUrl(
                clientId = clientId,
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
                clientIds = oauthClientIds,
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
}
