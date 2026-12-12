package com.example.baism_cw_6

import com.example.baism_cw_6.ui.theme.AuthConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class HttpStatusException(val code: Int, message: String) : Exception(message)

object UserInfoApi {

    private var userInfoEndpoint: String? = null

    /** Reads userinfo_endpoint from the OIDC Discovery document (once). */
    private suspend fun endpoint(): String = userInfoEndpoint ?: withContext(Dispatchers.IO) {
        val json = JSONObject(URL(AuthConfig.DISCOVERY_URL).readText())
        json.getString("userinfo_endpoint").also { userInfoEndpoint = it }
    }

    /** GET /userinfo with header "Authorization: Bearer <access_token>". */
    suspend fun getUserInfo(accessToken: String): JSONObject {
        val url = endpoint()
        return withContext(Dispatchers.IO) {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "GET"
                conn.setRequestProperty("Authorization", "Bearer $accessToken")
                conn.setRequestProperty("Accept", "application/json")

                val code = conn.responseCode
                if (code != 200) {
                    // 401 = missing / expired / invalid access token
                    throw HttpStatusException(code, "HTTP $code")
                }
                JSONObject(conn.inputStream.bufferedReader().readText())
            } finally {
                conn.disconnect()
            }
        }
    }
}
