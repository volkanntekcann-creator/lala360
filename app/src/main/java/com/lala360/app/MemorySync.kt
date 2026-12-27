package com.lala360.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal data class MemoryHttpResponse(val status: Int, val body: String)

internal interface MemorySyncTransport {
    fun execute(baseUrl: String, method: String, path: String, accessToken: String, body: String? = null): MemoryHttpResponse
}

internal class HttpMemorySyncTransport : MemorySyncTransport {
    override fun execute(baseUrl: String, method: String, path: String, accessToken: String, body: String?): MemoryHttpResponse {
        val connection = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 20000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            MemoryHttpResponse(status, stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }
}

internal data class MemorySyncResult(
    val memories: List<MemoryItem>,
    val pendingOutbox: List<PendingMemory>,
    val session: LalaSession,
    val uploaded: Int,
    val deleted: Int,
    val conflicts: Int,
    val downloaded: Int
)

internal class MemorySyncEngine(
    private val transport: MemorySyncTransport,
    private val refreshSession: (String) -> LalaSession,
    private val persistSession: (LalaSession) -> Boolean
) {
    fun sync(
        baseUrl: String,
        initialSession: LalaSession,
        localMemories: List<MemoryItem>,
        pendingOutbox: List<PendingMemory>,
        isSyncAllowed: () -> Boolean = { true }
    ): MemorySyncResult {
        require(baseUrl.startsWith("https://")) { "Hafıza senkronizasyonu için HTTPS gerekli." }
        var activeSession = initialSession
        var refreshedForRequest = false

        fun request(method: String, path: String, body: String? = null): MemoryHttpResponse {
            check(isSyncAllowed()) { "Hafıza senkronizasyon izni kapatıldı; kalan işlemler durduruldu." }
            var response = transport.execute(baseUrl, method, path, activeSession.accessToken, body)
            if (response.status == 401 && !refreshedForRequest) {
                val renewed = refreshSession(activeSession.refreshToken)
                if (!persistSession(renewed)) throw IllegalStateException("Yenilenen oturum güvenli kaydedilemedi.")
                activeSession = renewed
                refreshedForRequest = true
                check(isSyncAllowed()) { "Hafıza senkronizasyon izni kapatıldı; tekrar deneme durduruldu." }
                response = transport.execute(baseUrl, method, path, activeSession.accessToken, body)
            }
            return response
        }

        val remaining = pendingOutbox.toMutableList()
        var uploaded = 0
        var deleted = 0
        var conflicts = 0
        for (item in pendingOutbox) {
            when (item.operation) {
                MemoryOperation.UPSERT -> {
                    val content = JSONObject().put("title", item.title).put("detail", item.detail).toString()
                    val body = JSONObject().put("id", item.id).put("content", content).put("type", "manual").toString()
                    val response = request("POST", "/v1/memories", body)
                    when (response.status) {
                        in 200..299 -> {
                            val returnedId = JSONObject(response.body).optJSONObject("data")?.optString("id")
                            if (returnedId.equals(item.id, ignoreCase = true)) {
                                remaining.remove(item)
                                uploaded++
                            } else {
                                throw IllegalStateException("Sunucu hafıza kaydını doğrulayamadı; yerel kuyruk korundu.")
                            }
                        }
                        409 -> conflicts++
                        else -> throw IllegalStateException("Hafıza yükleme isteği HTTP ${response.status} hatası verdi.")
                    }
                }
                MemoryOperation.DELETE -> {
                    val response = request("DELETE", "/v1/memories/${item.id}")
                    if (response.status in 200..299) {
                        remaining.remove(item)
                        deleted++
                    } else {
                        throw IllegalStateException("Hafıza silme isteği HTTP ${response.status} hatası verdi; silme kuyruğu korundu.")
                    }
                }
            }
        }

        val listResponse = request("GET", "/v1/memories")
        if (listResponse.status !in 200..299) {
            throw IllegalStateException("Sunucudaki hafızalar alınamadı (HTTP ${listResponse.status}).")
        }
        val rows = JSONObject(listResponse.body).optJSONArray("data") ?: JSONArray()
        val merged = localMemories.toMutableList()
        val deletedIds = pendingOutbox.filter { it.operation == MemoryOperation.DELETE }.map { it.id }.toSet()
        var downloaded = 0
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val id = row.optString("id")
            val content = row.optString("content")
            if (id.isBlank() || content.isBlank() || deletedIds.any { it.equals(id, ignoreCase = true) }) continue
            val decoded = try {
                val value = JSONObject(content)
                MemoryItem(value.optString("title").ifBlank { "Senkronize hafıza" }, value.optString("detail").ifBlank { content }, id)
            } catch (_: Exception) {
                MemoryItem("Senkronize hafıza", content, id)
            }
            val existing = merged.firstOrNull { it.id.equals(id, ignoreCase = true) }
            if (existing == null) {
                merged.add(0, decoded)
                downloaded++
            } else if (existing.title != decoded.title || existing.detail != decoded.detail) {
                conflicts++
            }
        }
        require(merged.size <= MemoryBackup.MAX_MEMORY_RECORDS) { "Senkronize hafıza 10.000 kayıt sınırını aşıyor; yerel kayıtlar korunuyor." }
        return MemorySyncResult(merged, remaining, activeSession, uploaded, deleted, conflicts, downloaded)
    }
}
