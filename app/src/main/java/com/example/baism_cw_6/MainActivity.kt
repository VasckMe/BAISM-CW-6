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
            is Result.Processing -> status = "Exchanging authorization code for tokens..."
            is Result.Success -> status = "Logged in!"
            is Result.Cancelled -> status = "Login cancelled by user"
            is Result.Error -> status = "Login error: ${result.message}"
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
                        launcher.launch(flow.prepare())
                    } catch (e: Exception) {
                        status = "Error: ${e.message}"
                    }
                }
            },
        ) { Text("Log in") }

        Card(Modifier.fillMaxWidth()) {
            Text("Status: $status", Modifier.padding(12.dp))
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
