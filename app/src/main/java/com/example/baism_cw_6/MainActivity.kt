package com.example.baism_cw_6

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.baism_cw_6.ui.theme.AuthConfig
import dev.lokksmith.SingletonLokksmithProvider.lokksmith
import dev.lokksmith.client.Client
import dev.lokksmith.client.request.flow.AuthFlowResultProvider.Result
import dev.lokksmith.client.request.flow.authorizationCode.AuthorizationCodeFlow
import dev.lokksmith.client.request.flow.endSession.EndSessionFlow
import dev.lokksmith.client.request.parameter.Scope
import dev.lokksmith.compose.rememberAuthFlowLauncher
import dev.lokksmith.discoveryUrl
import dev.lokksmith.id
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Screen() } }
    }
}

/** Only the last 16 characters – never show the full token. */
fun String.last16(): String = "…" + takeLast(16)

@Composable
fun Screen() {
    val scope = rememberCoroutineScope()
    // Lokksmith opens the external browser (Custom Tab) and handles the redirect back
    val launcher = rememberAuthFlowLauncher()

    var client by remember { mutableStateOf<Client?>(null) }
    var status by remember { mutableStateOf("Connecting with Keycloak...") }
    var userInfo by remember { mutableStateOf<String?>(null) }
    var isLogout by remember { mutableStateOf(false) }

    // 1. Create the OIDC client via Discovery
    LaunchedEffect(Unit) {
        status = try {
            client = lokksmith.getOrCreate(AuthConfig.CLIENT_ID) {
                id = AuthConfig.CLIENT_ID
                discoveryUrl = AuthConfig.DISCOVERY_URL
            }
            "Client is ready! (Discovery OK)"
        } catch (e: Exception) {
            "Error: Keycloak unavailable (${e.message})"
        }
    }

    // 2. Observe tokens stored by Lokksmith
    val tokens by produceState<Client.Tokens?>(initialValue = null, client) {
        client?.tokens?.collect { value = it }
    }

    // 3. React to the result of the login flow
    LaunchedEffect(launcher.result) {
        when (val result = launcher.result) {
            is Result.Processing ->
                status = if (isLogout) "Logging out..." else "Exchanging authorization code for tokens..."
            is Result.Success -> {
                status = if (isLogout) "Logged out (session ended in Keycloak)" else "Logged in!"
                if (isLogout) userInfo = null
            }
            is Result.Cancelled -> status = if (isLogout) "Logout cancelled" else "Login cancelled by user"
            is Result.Error -> status = "Error: ${result.message}"
            Result.Undefined -> Unit
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("BAISM - OAuth 2.0 + OIDC", style = MaterialTheme.typography.titleLarge)

        Button(
            modifier = Modifier.fillMaxWidth(),
            enabled = client != null,
            onClick = {
                scope.launch {
                    try {
                        // Authorization Code Flow; PKCE (S256) is added by Lokksmith by default
                        val flow = client!!.authorizationCodeFlow(
                            AuthorizationCodeFlow.Request(
                                redirectUri = AuthConfig.REDIRECT_URI,
                                scope = setOf(Scope.Profile, Scope.Email), // + "openid" automatically
                            )
                        )
                        isLogout = false
                        launcher.launch(flow.prepare())
                    } catch (e: Exception) {
                        status = "Error: ${e.message}"
                    }
                }
            },
        ) { Text("Log in") }

        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                scope.launch {
                    // Use the current token as-is (no auto refresh) – so an expired token gives 401
                    val accessToken = tokens?.accessToken?.token
                    if (accessToken == null) {
                        status = "Error: no Access Token – log in first"
                        userInfo = null
                        return@launch
                    }
                    try {
                        status = "Requesting UserInfo..."
                        val json = UserInfoApi.getUserInfo(accessToken)
                        userInfo = listOf(
                            "sub" to json.optString("sub"),
                            "username" to json.optString("preferred_username"),
                            "name" to json.optString("name"),
                            "given_name" to json.optString("given_name"),
                            "family_name" to json.optString("family_name"),
                            "email" to json.optString("email"),
                        ).joinToString("\n") { (k, v) -> "$k: $v" }
                        status = "UserInfo OK"
                    } catch (e: HttpStatusException) {
                        userInfo = null
                        status = if (e.code == 401) {
                            "Error 401: Access Token expired or invalid – use Refresh token"
                        } else {
                            "Error: ${e.message}"
                        }
                    } catch (e: Exception) {
                        userInfo = null
                        status = "Error: Keycloak unavailable (${e.message})"
                    }
                }
            },
        ) { Text("Get user info") }

        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                scope.launch {
                    val c = client
                    if (c == null || tokens == null) {
                        status = "Error: not logged in – nothing to refresh"
                        return@launch
                    }
                    try {
                        status = "Refreshing tokens..."
                        // Lokksmith sends grant_type=refresh_token to the token endpoint
                        c.refresh()
                        status = "Tokens refreshed (new Access Token)"
                    } catch (e: Exception) {
                        // e.g. refresh token expired or session ended in Keycloak
                        status = "Refresh error: ${e.message}"
                    }
                }
            },
        ) { Text("Refresh token") }

        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                scope.launch {
                    val c = client
                    if (c == null || tokens == null) {
                        status = "Already logged out"
                        return@launch
                    }
                    try {
                        // OIDC RP-Initiated Logout: ends the session in Keycloak,
                        // Lokksmith then removes local tokens (resetTokens)
                        val flow = c.endSessionFlow(
                            EndSessionFlow.Request(redirectUri = AuthConfig.REDIRECT_URI)
                        )
                        if (flow == null) {
                            // provider has no end_session_endpoint -> only local logout
                            c.resetTokens()
                            userInfo = null
                            status = "Logged out locally only"
                        } else {
                            isLogout = true
                            launcher.launch(flow.prepare())
                        }
                    } catch (e: Exception) {
                        status = "Logout error: ${e.message}"
                    }
                }
            },
        ) { Text("Wyloguj się") }

        Card(Modifier.fillMaxWidth()) {
            Text("Status: $status", Modifier.padding(12.dp))
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("User info", style = MaterialTheme.typography.titleMedium)
                Text(userInfo ?: "No data")
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Tokens (last 16 chars)", style = MaterialTheme.typography.titleMedium)
                val t = tokens
                if (t == null) {
                    Text("No tokens – not logged in")
                } else {
                    Text("Access Token: ${t.accessToken.token.last16()}")
                    Text("ID Token: ${t.idToken.raw.last16()}")
                    Text("Refresh Token: ${t.refreshToken?.token?.last16() ?: "none"}")
                }
            }
        }
    }
}
