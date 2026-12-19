package com.lala360.app

import android.app.Activity
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long,
    val userId: String,
    val serverUrl: String
) {
    fun hasFreshAccessToken(nowEpochSeconds: Long, safetyWindowSeconds: Long = 60L): Boolean =
        expiresAtEpochSeconds > nowEpochSeconds + safetyWindowSeconds
}

internal class AuthSessionStore(context: Context) {
    private val preferences = context.getSharedPreferences("lala360_auth_vault", Context.MODE_PRIVATE)
    private val alias = "lala360.auth.session.v1"

    @Synchronized fun save(session: AuthSession) {
        val plain = JSONObject()
            .put("access_token", session.accessToken)
            .put("refresh_token", session.refreshToken)
            .put("expires_at", session.expiresAtEpochSeconds)
            .put("user_id", session.userId)
            .put("server_url", session.serverUrl).toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val packed = JSONObject()
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .toString()
        check(preferences.edit().putString("session", packed).commit()) { "Oturum güvenli alana kaydedilemedi." }
    }

    @Synchronized fun load(): AuthSession? {
        val packed = preferences.getString("session", null) ?: return null
        return try {
            val envelope = JSONObject(packed)
            val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
            val data = Base64.decode(envelope.getString("data"), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val json = JSONObject(String(cipher.doFinal(data), Charsets.UTF_8))
            AuthSession(
                json.getString("access_token"),
                json.getString("refresh_token"),
                json.getLong("expires_at"),
                json.optString("user_id"),
                json.getString("server_url")
            )
        } catch (_: Exception) {
            clear()
            null
        }
    }

    @Synchronized fun validAccessToken(baseUrl: String): String? {
        val current = load() ?: return null
        if (current.serverUrl != baseUrl.trimEnd('/')) return null
        if (current.hasFreshAccessToken(System.currentTimeMillis() / 1000L)) return current.accessToken
        return try {
            AuthApi.refresh(baseUrl, current.refreshToken).also { save(it) }.accessToken
        } catch (error: Exception) {
            val message = error.message.orEmpty()
            if (message.contains("REFRESH_REUSE_DETECTED") || message.contains("REFRESH_INVALID")) clear()
            throw error
        }
    }

    @Synchronized fun clear() {
        preferences.edit().remove("session").commit()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}

internal object AuthApi {
    fun challenge(baseUrl: String): JSONObject =
        request(baseUrl, "/v1/auth/challenge", JSONObject(), "POST")

    fun exchangeGoogleToken(baseUrl: String, challengeId: String, idToken: String): AuthSession {
        val response = request(
            baseUrl, "/v1/auth/google",
            JSONObject().put("challenge_id", challengeId).put("id_token", idToken), "POST"
        )
        return response.toSession(baseUrl)
    }

    fun refresh(baseUrl: String, refreshToken: String): AuthSession =
        request(baseUrl, "/v1/auth/refresh", JSONObject().put("refresh_token", refreshToken), "POST").toSession(baseUrl)

    fun logout(baseUrl: String, refreshToken: String) {
        request(baseUrl, "/v1/auth/logout", JSONObject().put("refresh_token", refreshToken), "POST")
    }

    private fun JSONObject.toSession(baseUrl: String): AuthSession {
        val access = optString("access_token")
        val refresh = optString("refresh_token")
        val ttl = optLong("expires_in", 0L)
        if (access.isBlank() || refresh.isBlank() || ttl <= 0L) {
            throw IllegalStateException("Oturum servisi geçersiz yanıt verdi.")
        }
        return AuthSession(access, refresh, System.currentTimeMillis() / 1000L + ttl, optString("user_id"), baseUrl.trimEnd('/'))
    }

    private fun request(baseUrl: String, path: String, payload: JSONObject, method: String): JSONObject {
        val connection = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-store")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = JSONObject(body.ifBlank { "{}" })
            if (status !in 200..299) {
                val code = json.optJSONObject("error")?.optString("code").orEmpty()
                throw IllegalStateException(if (code.isNotBlank()) "Oturum hatası: $code" else "Oturum HTTP $status hatası.")
            }
            return json
        } finally {
            connection.disconnect()
        }
    }
}

internal suspend fun performGoogleSignIn(activity: Activity, baseUrl: String): AuthSession {
    val challenge = withContext(Dispatchers.IO) { AuthApi.challenge(baseUrl) }
    val option = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(false)
        .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
        .setNonce(challenge.getString("nonce"))
        .build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    val credential = CredentialManager.create(activity).getCredential(activity, request).credential
    if (credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        throw IllegalStateException("Google kimlik bilgisi alınamadı.")
    }
    val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
    return withContext(Dispatchers.IO) {
        AuthApi.exchangeGoogleToken(baseUrl, challenge.getString("challenge_id"), idToken)
    }
}
