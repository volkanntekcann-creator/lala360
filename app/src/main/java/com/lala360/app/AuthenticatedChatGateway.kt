package com.lala360.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal class GatewayHttpException(
    val statusCode: Int,
    val errorCode: String
) : IllegalStateException(
    if (errorCode.isBlank()) "Sunucu HTTP $statusCode hatası verdi."
    else "Sunucu isteği reddetti: $errorCode (HTTP $statusCode)."
)

internal data class AuthenticatedChatResult(
    val reply: LalaReply,
    val session: LalaSession
)

internal class AuthenticatedChatGateway(
    private val baseUrl: String,
    private val sessionClient: GoogleSessionClient,
    private val sessionVault: SessionTokenVault
) {
    suspend fun send(
        initialSession: LalaSession,
        message: String,
        history: List<ChatMessage>,
        memoryTransferEnabled: Boolean
    ): AuthenticatedChatResult {
        var activeSession = initialSession
        if (activeSession.accessExpiresAtEpochSeconds <= System.currentTimeMillis() / 1000L + 45) {
            activeSession = rotate(activeSession)
        }
        return try {
            AuthenticatedChatResult(
                request(activeSession.accessToken, message, history, memoryTransferEnabled),
                activeSession
            )
        } catch (error: GatewayHttpException) {
            if (error.statusCode != 401) throw error
            activeSession = rotate(activeSession)
            AuthenticatedChatResult(
                request(activeSession.accessToken, message, history, memoryTransferEnabled),
                activeSession
            )
        }
    }

    private suspend fun rotate(session: LalaSession): LalaSession {
        val refreshed = sessionClient.refresh(session.refreshToken)
        check(sessionVault.save(refreshed)) {
            "Yenilenen oturum güvenli alana kaydedilemedi; güvenlik için sohbet durduruldu."
        }
        return refreshed
    }

    private suspend fun request(
        accessToken: String,
        message: String,
        history: List<ChatMessage>,
        memoryTransferEnabled: Boolean
    ): LalaReply = withContext(Dispatchers.IO) {
        val url = URL(baseUrl.trimEnd('/') + "/v1/chat")
        require(url.protocol.equals("https", ignoreCase = true)) {
            "Oturumlu sohbet için HTTPS bağlantısı zorunludur."
        }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 45000
            instanceFollowRedirects = false
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        try {
            val body = buildV1ChatRequestBody(message, history, memoryTransferEnabled)
            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = JSONObject(text.ifBlank { "{}" })
            if (status !in 200..299) {
                val code = json.optJSONObject("error")?.optString("code").orEmpty()
                throw GatewayHttpException(status, code)
            }
            val data = json.optJSONObject("data")
                ?: throw IllegalStateException("v1 API yanıtında data alanı bulunamadı.")
            val reply = data.optString("reply").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Sunucu boş yanıt döndürdü.")
            val source = if (!memoryTransferEnabled) MEMORY_SOURCE_NONE
                else normalizeMemorySource(data.optString("memory_source").takeIf { it.isNotBlank() })
            LalaReply(reply, source)
        } finally {
            connection.disconnect()
        }
    }
}
