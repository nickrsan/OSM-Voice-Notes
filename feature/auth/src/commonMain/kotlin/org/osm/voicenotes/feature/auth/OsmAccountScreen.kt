package org.osm.voicenotes.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.osm.voicenotes.core.model.OsmEnvironment
import org.osm.voicenotes.core.ui.OsmEnvironmentChip
import org.osm.voicenotes.core.ui.OsmScreen

/**
 * OpenStreetMap Account & OAuth 2.0 PKCE Login screen displaying the authenticated
 * OSM username, active environment (Sandbox vs. Production), and login/logout actions.
 */
@Composable
fun OsmAccountScreen(
    state: OsmAuthUiState,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
    onSelectEnvironment: (OsmEnvironment) -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OsmScreen(
        title = "OpenStreetMap account",
        modifier = modifier,
        onBackClick = onBackClick,
        backContentDescription = "Back to settings",
        actions = { OsmEnvironmentChip(state.activeEnvironment) }
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    val profile = state.signedInProfile
                    if (profile != null) {
                        Text(
                            text = "Signed in as ${profile.displayName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics {
                                contentDescription = "Signed in to OpenStreetMap as ${profile.displayName}"
                            }
                        )
                        Text(
                            text = "OSM User ID: #${profile.osmUserId} • Scopes: ${profile.scope}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Token Environment: ${profile.environment.displayName}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onLogoutClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .semantics {
                                    contentDescription = "Sign out of OpenStreetMap account"
                                }
                        ) {
                            Text("Sign Out of OpenStreetMap")
                        }
                    } else {
                        Text(
                            text = "Not Signed In",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Sign in with your OpenStreetMap account using OAuth 2.0 with PKCE so approved voice notes and comments are attributed to your OSM profile.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        // A stored sign-in that is not usable here belongs to the other server.
                        state.currentProfile?.let { other ->
                            Text(
                                text = "You are signed in as ${other.displayName} on ${other.environment.displayName}. " +
                                    "Signing in here replaces that sign-in.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = onLoginClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .semantics {
                                    contentDescription = "Sign in with OpenStreetMap OAuth 2.0"
                                }
                        ) {
                            Text(
                                text = "Sign In with OpenStreetMap (OAuth 2.0 PKCE)",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Environment Selector (Sandbox Default vs Production)
            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "Target OpenStreetMap Server",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OsmEnvironment.entries.forEach { env ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                        ) {
                            RadioButton(
                                selected = state.activeEnvironment == env,
                                onClick = { onSelectEnvironment(env) },
                                modifier = Modifier.semantics {
                                    contentDescription = "Select ${env.displayName}"
                                }
                            )
                            Text(
                                text = env.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            }

            state.errorMessage?.let { error ->
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
