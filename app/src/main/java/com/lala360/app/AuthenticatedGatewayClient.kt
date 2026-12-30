package com.lala360.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val refreshMutex = Mutex()

internal class SessionExpiredException(message: String) : IllegalStateException(message)

internal fun shouldRefreshAccessToken(expiresAtEpochSeconds: Long, nowEpochSeconds: Long): Boolean =
    expiresAtEpochSeconds <= nowEpochSeconds + 60

internal fun matchesExpectedSessionOwner(expectedUserId: String?, actualUserId: String): Boolean =
    expectedUserId == null || expectedUserId == actualUserId

internal fun parseServerMemoryConsent(value: JSONObject): Boolean {
    val data = value.optJSONObject("data") ?: return false
    return data.opt("enabled") == java.lang.Boolean.TRUE
}

internal class AuthenticatedGatewayClient(
    private val context: Context,
    private val gatewayUrl: String,
    private val webClientId: String,
    private val sessionVault: SessionTokenVault
) {
    suspend fun loadMemoryConsent(): Boolean = request(
        path = "/v1/privacy/memory-consent",
        method = "GET"
    ).let(::parseServerMemoryConsent)

    suspend fun updateMemoryConsent(enabled: Boolean): Boolean {
        val result = request(
            path = "/v1/privacy/memory-consent",
            method = "PUT",
            body = JSONObject().put("enabled", enabled).put("consent_version", "v1")
        )
        val saved = parseServerMemoryConsent(result)
        check(saved == enabled) { "Sunucu hafıza izni değişikliğini doğrulamadı." }
        return saved
    }

    /**
     * Delivers one account-bound local mutation to the existing authenticated memory API.
     * POST is idempotent for the stable local ID; an exact-ID conflict is updated with PUT.
     * A server tombstone conflict is deliberately propagated and never converted to an upsert.
     */
    suspend fun syncMemoryMutation(entry: MemoryOutboxEntry) {
        require(entry.ownerUserId.isNotBlank()) { "Hafıza işlemi bir hesaba bağlı değil." }
        require(entry.memoryId.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "Hafıza kimliği geçersiz." }
        when (entry.operation) {
            MemoryMutationType.UPSERT -> {
                val body = JSONObject()
                    .put("id", entry.memoryId)
                    .put("content", buildRemoteMemoryContent(entry.title, entry.detail))
                    .put("type", "manual")
                try {
                    request(path = "/v1/memories", method = "POST", body = body, expectedUserId = entry.ownerUserId)
                } catch (error: Exception) {
                    if (error.message?.contains("MEMORY_ALREADY_EXISTS") != true) throw error
                    request(path = "/v1/memories/${entry.memoryId}", method = "PUT", body = body, expectedUserId = entry.ownerUserId)
                }
            }
            MemoryMutationType.DELETE -> {
                try {
                    request(path = "/v1/memories/${entry.memoryId}", method = "DELETE", expectedUserId = entry.ownerUserId)
                } catch (error: Exception) {
                    // A missing record is already in the desired state; other errors stay queued.
                    if (error.message?.contains("MEMORY_NOT_FOUND") != true) throw error
                }
            }
        }
    }

    suspend fun chat(
        message: String,
        history: List<ChatMessage>,
        memoryPermission: Boolean
    ): LalaReply {
        val result = request(
            path = "/v1/chat",
            method = "POST",
            body = buildAuthenticatedChatRequestBody(message, history, memoryPermission)
        )
        val reply = result.optString("reply").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Sunucu boş yanıt döndürdü.")
        return LalaReply(reply, normalizeMemorySource(result.optString("memory_source")))
    }

    private suspend fun request(
        path: String,
        method: String,
        body: JSONObject? = null,
        expectedUserId: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val base = gatewayUrl.trim().trimEnd('/')
        val parsedUrl = URL(base)
        require(parsedUrl.protocol.equals("https", ignoreCase = true) && parsedUrl.host.isNotBlank()) {
            "Kimlik doğrulamalı istekler için HTTPS sunucu adresi gerekli."
        }
        var session = sessionVault.load() ?: throw SessionExpiredException("Google oturumu bulunamadı.")
        if (!matchesExpectedSessionOwner(expectedUserId, session.userId)) {
            throw SessionExpiredException("Hafıza işleminin sahibi olan Google hesabı açık değil.")
        }
        if (shouldRefreshAccessToken(session.accessExpiresAtEpochSeconds, System.currentTimeMillis() / 1000L)) {
            session = refreshSession(session)
        }

        var response = send(base, path, method, body, session.accessToken)
        if (response.status == 401) {
            session = refreshSession(session)
            response = send(base, path, method, body, session.accessToken)
        }
        if (response.status == 401) {
            sessionVault.clear()
            throw SessionExpiredException("Google oturumunun süresi doldu. Yeniden giriş yap.")
        }
        if (response.status !in 200..299) {
            val code = response.payload.optJSONObject("error")?.optString("code").orEmpty()
            throw IllegalStateException(
                if (code.isNotBlank()) "Sunucu isteği reddetti (HTTP ${response.status}, $code)."
                else "Sunucu isteği reddetti (HTTP ${response.status})."
            )
        }
        unwrapGatewayResponse(response.payload)
    }

    private suspend fun refreshSession(current: LalaSession): LalaSession =
        refreshMutex.withLock {
            // Another request may already have rotated the refresh token. Always reload the
            // vault under the shared lock so concurrent requests cannot trigger reuse detection.
            val latest = sessionVault.load()
                ?: throw SessionExpiredException("Google oturumu bulunamadı. Yeniden giriş yap.")
            if (latest.userId != current.userId) {
                throw SessionExpiredException("Google hesabı değişti. Yeniden giriş yap.")
            }
            if (latest.refreshToken != current.refreshToken &&
                !shouldRefreshAccessToken(latest.accessExpiresAtEpochSeconds, System.currentTimeMillis() / 1000L)) {
                return@withLock latest
            }
            val refreshed = try {
                GoogleSessionClient(
                    context = context,
                    gatewayUrl = gatewayUrl,
                    webClientId = webClientId
                ).refresh(latest.refreshToken)
            } catch (error: Exception) {
                if (error.message?.contains("HTTP 401") == true ||
                    error.message?.contains("REFRESH_INVALID") == true ||
                    error.message?.contains("REFRESH_REUSE_DETECTED") == true) {
                    sessionVault.clear()
                    throw SessionExpiredException("Google oturumunun süresi doldu. Yeniden giriş yap.")
                }
                throw IllegalStateException("Oturum yenilenemedi. Ağ bağlantını kontrol edip tekrar dene.")
            }
            check(sessionVault.save(refreshed)) { "Yenilenen oturum güvenli biçimde kaydedilemedi." }
            refreshed
        }


    private data class ApiResponse(val status: Int, val payload: JSONObject)

    private fun send(
        base: String,
        path: String,
        method: String,
        body: JSONObject?,
        accessToken: String
    ): ApiResponse {
        val connection = (URL(base + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 45000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Cache-Control", "no-store")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(1_000_000) }.orEmpty()
            ApiResponse(status, if (text.isBlank()) JSONObject() else JSONObject(text))
        } finally {
            connection.disconnect()
        }
    }
}

internal fun buildRemoteMemoryContent(title: String, detail: String): String =
    listOf(title.trim(), detail.trim()).filter { it.isNotBlank() }.joinToString("\n").take(5000)

internal const val MAX_AUTHENTICATED_CHAT_BYTES = 22_000

internal fun buildAuthenticatedChatRequestBody(
    message: String,
    history: List<ChatMessage>,
    memoryPermission: Boolean
): JSONObject {
    require(message.isNotBlank() && message.length <= 8000) { "Mesaj en fazla 8000 karakter olabilir." }
    val base = JSONObject()
        .put("message", message)
        .put("history", JSONArray())
        .put("memory_permission", memoryPermission)
    require(base.toString().toByteArray(Charsets.UTF_8).size <= MAX_AUTHENTICATED_CHAT_BYTES) {
        "Mesaj sunucu istek sınırını aşıyor."
    }

    val allowedHistory = filterHistoryForMemoryPermission(history, memoryPermission).takeLast(12)
    val selected = mutableListOf<ChatMessage>()
    for (item in allowedHistory.asReversed()) {
        val candidate = listOf(item) + selected
        val historyJson = JSONArray()
        candidate.forEach { entry ->
            historyJson.put(JSONObject()
                .put("role", if (entry.fromUser) "user" else "assistant")
                .put("content", entry.text.take(4000)))
        }
        val candidateBody = JSONObject()
            .put("message", message)
            .put("history", historyJson)
            .put("memory_permission", memoryPermission)
        if (candidateBody.toString().toByteArray(Charsets.UTF_8).size > MAX_AUTHENTICATED_CHAT_BYTES) break
        selected.clear()
        selected.addAll(candidate)
    }

    val historyJson = JSONArray()
    selected.forEach { item ->
        historyJson.put(JSONObject()
            .put("role", if (item.fromUser) "user" else "assistant")
            .put("content", item.text.take(4000)))
    }
    return JSONObject()
        .put("message", message)
        .put("history", historyJson)
        .put("memory_permission", memoryPermission)
}
