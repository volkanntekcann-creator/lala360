package com.lala360.app

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Worker success responses wrap payloads in { data, request_id }; auth endpoints return direct JSON. */
internal fun unwrapGatewayResponse(value: JSONObject): JSONObject =
    value.optJSONObject("data") ?: value

internal class GoogleSessionClient(
    private val context: Context,
    private val gatewayUrl: String,
    private val webClientId: String
) {
    suspend fun signIn(): LalaSession {
        require(webClientId.isNotBlank()) { "Google oturum ayarı henüz tamamlanmadı." }
        val baseUrl = secureBaseUrl()
        val challenge = post(baseUrl, "/v1/auth/challenge", JSONObject())

        val option = GetGoogleIdOption.Builder()
            .setServerClientId(webClientId)
            .setNonce(challenge.getString("nonce"))
            .setFilterByAuthorizedAccounts(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val response = CredentialManager.create(context).getCredential(context, request)
        val credential = response.credential
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw IllegalStateException("Google kimlik bilgisi alınamadı.")
        }

        val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
        val session = post(
            baseUrl,
            "/v1/auth/google",
            JSONObject()
                .put("challenge_id", challenge.getString("challenge_id"))
                .put("id_token", googleCredential.idToken)
        )
        return sessionFrom(session)
    }

    suspend fun refresh(refreshToken: String): LalaSession {
        require(refreshToken.isNotBlank()) { "Oturum yenileme anahtarı boş olamaz." }
        val response = post(
            secureBaseUrl(),
            "/v1/auth/refresh",
            JSONObject().put("refresh_token", refreshToken)
        )
        return sessionFrom(response)
    }

    suspend fun logout(refreshToken: String) {
        try {
            if (refreshToken.isNotBlank()) {
                post(
                    secureBaseUrl(),
                    "/v1/auth/logout",
                    JSONObject().put("refresh_token", refreshToken)
                )
            }
        } finally {
            // Clear the provider state even when the network is unavailable.
            runCatching {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            }
        }
    }

    private fun secureBaseUrl(): String {
        val value = gatewayUrl.trim().trimEnd('/')
        val parsed = URL(value)
        require(parsed.protocol.equals("https", ignoreCase = true) && parsed.host.isNotBlank()) {
            "Oturum işlemleri için HTTPS sunucu adresi gerekli."
        }
        return value
    }

    private fun sessionFrom(value: JSONObject): LalaSession {
        val accessToken = value.getString("access_token")
        val refreshToken = value.getString("refresh_token")
        val userId = value.getString("user_id")
        val accessTtl = value.getLong("expires_in")
        val refreshTtl = value.getLong("refresh_expires_in")
        require(accessToken.isNotBlank() && refreshToken.isNotBlank() && userId.isNotBlank()) {
            "Sunucu geçersiz oturum bilgisi döndürdü."
        }
        require(accessTtl in 1..86_400 && refreshTtl in 1..2_592_000) {
            "Sunucu geçersiz oturum süresi döndürdü."
        }
        val now = System.currentTimeMillis() / 1000L
        return LalaSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            userId = userId,
            accessExpiresAtEpochSeconds = now + accessTtl,
            refreshExpiresAtEpochSeconds = now + refreshTtl
        )
    }

    private suspend fun post(baseUrl: String, path: String, body: JSONObject): JSONObject =
        withContext(Dispatchers.IO) {
            val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 15000
                instanceFollowRedirects = false
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            try {
                connection.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val parsed = if (text.isBlank()) JSONObject() else JSONObject(text)
                if (status !in 200..299) {
                    val code = parsed.optJSONObject("error")?.optString("code").orEmpty()
                    val suffix = if (code.isBlank()) "" else ": " + code
                    throw IllegalStateException("Oturum işlemi başarısız (HTTP $status$suffix).")
                }
                unwrapGatewayResponse(parsed)
            } finally {
                connection.disconnect()
            }
        }
}
