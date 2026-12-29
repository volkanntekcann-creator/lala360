package com.lala360.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal data class GoogleAuthChallenge(val challengeId: String, val nonce: String)

internal class AuthApi(
    private val baseUrl: String,
    private val connectionFactory: (URL) -> HttpURLConnection = {
        it.openConnection() as HttpURLConnection
    },
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    fun createChallenge(): GoogleAuthChallenge {
        val response = request("/v1/auth/challenge", "POST", JSONObject())
        return GoogleAuthChallenge(
            response.getString("challenge_id"),
            response.getString("nonce")
        )
    }

    fun exchangeGoogleToken(challengeId: String, idToken: String): AuthSession {
        require(challengeId.isNotBlank() && idToken.isNotBlank())
        return parseSession(
            request(
                "/v1/auth/google",
                "POST",
                JSONObject().put("challenge_id", challengeId).put("id_token", idToken)
            )
        )
    }

    fun refresh(refreshToken: String): AuthSession {
        require(refreshToken.isNotBlank())
        return parseSession(
            request("/v1/auth/refresh", "POST", JSONObject().put("refresh_token", refreshToken))
        )
    }

    fun logout(refreshToken: String) {
        if (refreshToken.isBlank()) return
        request("/v1/auth/logout", "POST", JSONObject().put("refresh_token", refreshToken))
    }

    fun chat(
        accessToken: String,
        message: String,
        history: List<ChatMessage>,
        memoryPermission: Boolean,
        memoryIds: List<String> = emptyList()
    ): LalaReply {
        val historyJson = JSONArray()
        if (memoryPermission) {
            history.takeLast(12).forEach { item ->
                historyJson.put(
                    JSONObject()
                        .put("role", if (item.fromUser) "user" else "assistant")
                        .put("content", item.text.take(4000))
                )
            }
        }
        val idsJson = JSONArray()
        if (memoryPermission) memoryIds.take(20).forEach(idsJson::put)
        val body = JSONObject()
            .put("message", message)
            .put("memory_permission", memoryPermission)
            .put("history", historyJson)
            .put("memory_ids", idsJson)
        val envelope = request("/v1/chat", "POST", body, accessToken)
        val data = envelope.optJSONObject("data") ?: JSONObject()
        val reply = data.optString("reply")
        check(reply.isNotBlank()) { "Sunucu boş yanıt döndürdü." }
        val source = if (!memoryPermission) MEMORY_SOURCE_NONE
            else normalizeMemorySource(data.optString("memory_source").takeIf { it.isNotBlank() })
        return LalaReply(reply, source)
    }

    private fun parseSession(json: JSONObject): AuthSession {
        val access = json.getString("access_token")
        val refresh = json.getString("refresh_token")
        val expiresIn = json.getLong("expires_in")
        val userId = json.getString("user_id")
        require(access.isNotBlank() && refresh.isNotBlank() && expiresIn in 1..86400 && userId.isNotBlank())
        return AuthSession(access, refresh, nowMillis() + expiresIn * 1000L, userId)
    }

    private fun request(
        path: String,
        method: String,
        body: JSONObject,
        accessToken: String? = null
    ): JSONObject {
        require(baseUrl.startsWith("https://")) { "Güvenli sunucu adresi gerekli." }
        val connection = connectionFactory(URL(baseUrl.trimEnd('/') + path)).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 45000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            accessToken?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
        try {
            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = JSONObject(raw.ifBlank { "{}" })
            if (status !in 200..299) {
                val error = json.optJSONObject("error")
                val code = error?.optString("code")?.takeIf { it.isNotBlank() }
                    ?: "HTTP_$status"
                throw AuthApiException(code, status)
            }
            return json
        } finally {
            connection.disconnect()
        }
    }
}

internal class AuthApiException(
    val code: String,
    val httpStatus: Int
) : IllegalStateException("Kimlik doğrulama isteği başarısız: $code")
