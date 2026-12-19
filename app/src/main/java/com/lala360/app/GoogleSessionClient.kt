package com.lala360.app

import android.content.Context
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

internal class GoogleSessionClient(
    private val context: Context,
    private val gatewayUrl: String,
    private val webClientId: String
) {
    suspend fun signIn(): LalaSession {
        require(webClientId.isNotBlank()) { "Google oturum ayarı henüz tamamlanmadı." }
        val baseUrl = gatewayUrl.trim().trimEnd('/')
        require(baseUrl.startsWith("https://")) { "Güvenli sunucu adresi gerekli." }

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
        val session = post(baseUrl, "/v1/auth/google", JSONObject()
            .put("challenge_id", challenge.getString("challenge_id"))
            .put("id_token", googleCredential.idToken))
        return sessionFrom(session)
    }

    suspend fun refresh(refreshToken: String): LalaSession {
        val baseUrl = gatewayUrl.trim().trimEnd('/')
        val response = post(baseUrl, "/v1/auth/refresh", JSONObject().put("refresh_token", refreshToken))
        return sessionFrom(response)
    }

    fun refreshBlocking(refreshToken: String): LalaSession {
        val baseUrl = gatewayUrl.trim().trimEnd('/')
        val connection = (URL(baseUrl + "/v1/auth/refresh").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val body = JSONObject().put("refresh_token", refreshToken).toString()
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val parsed = if (text.isBlank()) JSONObject() else JSONObject(text)
            if (status !in 200..299) throw IllegalStateException("Oturum yenilenemedi (HTTP $status).")
            sessionFrom(parsed)
        } finally {
            connection.disconnect()
        }
    }

    suspend fun logout(refreshToken: String) {
        val baseUrl = gatewayUrl.trim().trimEnd('/')
        post(baseUrl, "/v1/auth/logout", JSONObject().put("refresh_token", refreshToken))
    }

    private fun sessionFrom(value: JSONObject): LalaSession {
        val now = System.currentTimeMillis() / 1000L
        return LalaSession(
            accessToken = value.getString("access_token"),
            refreshToken = value.getString("refresh_token"),
            userId = value.getString("user_id"),
            accessExpiresAtEpochSeconds = now + value.getLong("expires_in"),
            refreshExpiresAtEpochSeconds = now + value.getLong("refresh_expires_in")
        )
    }

    private suspend fun post(baseUrl: String, path: String, body: JSONObject): JSONObject =
        withContext(Dispatchers.IO) {
            val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            try {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val parsed = if (text.isBlank()) JSONObject() else JSONObject(text)
                if (status !in 200..299) {
                    val code = parsed.optJSONObject("error")?.optString("code").orEmpty()
                    val suffix = if (code.isBlank()) "" else ": " + code
                    throw IllegalStateException("Oturum işlemi başarısız (" + status + suffix + ").")
                }
                parsed
            } finally {
                connection.disconnect()
            }
        }
}
