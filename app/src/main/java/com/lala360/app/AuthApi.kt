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

    fun upsertMemory(accessToken: String, item: MemoryItem) {
        val content = JSONObject().put("title", item.title).put("detail", item.detail).toString()
        request(
            "/v1/memories",
            "POST",
            JSONObject().put("id", item.id).put("content", content).put("type", "manual"),
            accessToken
        )
    }

    fun deleteMemory(accessToken: String, memoryId: String) {
        require(memoryId.isNotBlank())
        request("/v1/memories/" + java.net.URLEncoder.encode(memoryId, "UTF-8"), "DELETE", null, accessToken)
    }

    fun listMemories(accessToken: String): List<MemoryItem> {
        val envelope = request("/v1/memories", "GET", null, accessToken)
        val data = envelope.optJSONArray("data") ?: JSONArray()
        return (0 until data.length()).mapNotNull { index ->
            val row = data.optJSONObject(index) ?: return@mapNotNull null
            val content = row.optString("content")
            val decoded = runCatching { JSONObject(content) }.getOrNull()
            val title = decoded?.optString("title").orEmpty()
            val detail = decoded?.optString("detail").orEmpty()
            if (title.isBlank() || detail.isBlank()) null
            else MemoryItem(title, detail, row.optString("id"))
        }
    }

    fun syncOutbox(accessToken: String, entries: List<MemoryOutboxEntry>): List<String> {
        val acknowledged = mutableListOf<String>()
        entries.sortedBy { it.createdAtMillis }.forEach { entry ->
            when (entry.operation) {
                MemoryMutationType.UPSERT -> {
                    val content = JSONObject()
                        .put("title", entry.title)
                        .put("detail", entry.detail)
                        .toString()
                    request(
                        "/v1/memories",
                        "POST",
                        JSONObject().put("id", entry.memoryId)
                            .put("content", content).put("type", "manual"),
                        accessToken
                    )
                }
                MemoryMutationType.DELETE -> deleteMemory(accessToken, entry.memoryId)
            }
            acknowledged += entry.operationId
        }
        return acknowledged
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
        body: JSONObject?,
        accessToken: String? = null
    ): JSONObject {
        require(baseUrl.startsWith("https://")) { "Güvenli sunucu adresi gerekli." }
        val connection = connectionFactory(URL(baseUrl.trimEnd('/') + path)).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 45000
            doOutput = body != null
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            accessToken?.let { setRequestProperty("Authorization", "Bearer $it") }
        }
        try {
            if (body != null) {
                connection.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }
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
