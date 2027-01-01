package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

class AuthApiOutboxReplayTest {
    private data class StubResponse(val status: Int, val body: String)
    private data class RecordedRequest(
        val path: String,
        val method: String,
        val authorization: String?,
        val body: String
    )

    private class RecordingConnection(
        url: URL,
        private val response: StubResponse,
        private val recorded: MutableList<RecordedRequest>
    ) : HttpURLConnection(url) {
        private val requestBody = ByteArrayOutputStream()

        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
        override fun getOutputStream(): OutputStream = requestBody
        override fun getResponseCode(): Int {
            recorded += RecordedRequest(
                url.path,
                requestMethod,
                getRequestProperty("Authorization"),
                requestBody.toString("UTF-8")
            )
            return response.status
        }
        override fun getInputStream() =
            ByteArrayInputStream(response.body.toByteArray(Charsets.UTF_8))
        override fun getErrorStream() =
            if (response.status !in 200..299) ByteArrayInputStream(response.body.toByteArray(Charsets.UTF_8))
            else null
    }

    private fun api(
        responses: List<StubResponse>,
        recorded: MutableList<RecordedRequest>
    ): AuthApi {
        val pending = responses.toMutableList()
        return AuthApi("https://lala360.test", connectionFactory = { url ->
            check(pending.isNotEmpty()) { "Unexpected extra HTTP request: $url" }
            RecordingConnection(url, pending.removeAt(0), recorded)
        })
    }

    private fun entry(
        id: String,
        operationId: String,
        operation: MemoryMutationType,
        createdAt: Long
    ) = MemoryOutboxEntry(
        operationId = operationId,
        memoryId = id,
        operation = operation,
        title = if (operation == MemoryMutationType.DELETE) "" else "Synthetic title",
        detail = if (operation == MemoryMutationType.DELETE) "" else "Synthetic detail",
        createdAtMillis = createdAt
    )

    @Test fun partialFailureCanReplayTheSameUpsertIdsAndAcknowledgeAfterRetry() {
        val entries = listOf(
            entry("memory-a", "op-a", MemoryMutationType.UPSERT, 1L),
            entry("memory-b", "op-b", MemoryMutationType.UPSERT, 2L)
        )
        val firstAttempt = mutableListOf<RecordedRequest>()
        // The durable queue is owned by the caller and must remain available for replay
        // when any request in the batch fails.
        val persistedQueueBefore = encodeMemoryOutbox(entries)
        val failedApi = api(
            listOf(
                StubResponse(201, """{"data":{"id":"memory-a"}}"""),
                StubResponse(503, """{"error":{"code":"TEMPORARY_UNAVAILABLE","message":"retry"}}""")
            ),
            firstAttempt
        )

        assertThrows(AuthApiException::class.java) {
            failedApi.syncOutbox("access-test-token", entries)
        }
        assertEquals(2, firstAttempt.size)
        assertEquals(persistedQueueBefore, encodeMemoryOutbox(entries))
        assertEquals(listOf("op-a", "op-b"), decodeMemoryOutbox(persistedQueueBefore).entries.map { it.operationId })
        assertEquals("/v1/memories", firstAttempt[0].path)
        assertEquals("POST", firstAttempt[0].method)
        assertEquals("Bearer access-test-token", firstAttempt[0].authorization)
        assertEquals("memory-a", org.json.JSONObject(firstAttempt[0].body).getString("id"))

        val replay = mutableListOf<RecordedRequest>()
        val replayApi = api(
            listOf(
                StubResponse(200, """{"data":{"id":"memory-a"}}"""),
                StubResponse(201, """{"data":{"id":"memory-b"}}""")
            ),
            replay
        )
        val acknowledged = replayApi.syncOutbox("access-test-token", entries)

        assertEquals(listOf("op-a", "op-b"), acknowledged)
        assertEquals(listOf("memory-a", "memory-b"), replay.map {
            org.json.JSONObject(it.body).getString("id")
        })
        assertEquals(listOf("Bearer access-test-token", "Bearer access-test-token"), replay.map { it.authorization })
    }

    @Test fun repeatedDeleteAfterLostResponseUsesTheSameMemoryIdAndWaitsForServerAck() {
        val deletion = entry("memory-deleted", "delete-op", MemoryMutationType.DELETE, 1L)
        val firstAttempt = mutableListOf<RecordedRequest>()
        assertThrows(AuthApiException::class.java) {
            api(
                listOf(StubResponse(503, """{"error":{"code":"TEMPORARY_UNAVAILABLE","message":"retry"}}""")),
                firstAttempt
            ).syncOutbox("access-test-token", listOf(deletion))
        }

        val replay = mutableListOf<RecordedRequest>()
        val acknowledged = api(
            listOf(StubResponse(200, """{"data":{"deleted":true,"vector_cleanup":"completed"}}""")),
            replay
        ).syncOutbox("access-test-token", listOf(deletion))

        assertEquals(listOf("delete-op"), acknowledged)
        assertEquals("/v1/memories/memory-deleted", replay.single().path)
        assertEquals("DELETE", replay.single().method)
        assertEquals("Bearer access-test-token", replay.single().authorization)
    }

    @Test fun deletedMemoryConflictDoesNotAcknowledgeAStaleUpsert() {
        val staleUpsert = entry("memory-tombstoned", "stale-upsert", MemoryMutationType.UPSERT, 1L)
        val requests = mutableListOf<RecordedRequest>()

        val error = assertThrows(AuthApiException::class.java) {
            api(
                listOf(StubResponse(
                    409,
                    """{"error":{"code":"MEMORY_DELETED","message":"deleted memory cannot be recreated"}}"""
                )),
                requests
            ).syncOutbox("access-test-token", listOf(staleUpsert))
        }

        assertEquals("MEMORY_DELETED", error.code)
        assertEquals(409, error.httpStatus)
        assertEquals(1, requests.size)
    }
}
