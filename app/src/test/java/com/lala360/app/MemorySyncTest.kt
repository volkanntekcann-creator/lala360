package com.lala360.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemorySyncTest {
    private val id1 = "00000000-0000-0000-0000-000000000001"
    private val id2 = "00000000-0000-0000-0000-000000000002"
    private val session = LalaSession("access-old", "refresh-old", "google:user", 1000L, 2000L)
    private val renewed = LalaSession("access-new", "refresh-new", "google:user", 2000L, 3000L)

    @Test
    fun acknowledgedUploadIsRemovedAndServerMemoryIsDownloaded() {
        val transport = FakeTransport { method, _, token, body ->
            when (method) {
                "POST" -> MemoryHttpResponse(200, JSONObject().put("data", JSONObject().put("id", JSONObject(body!!).getString("id"))).toString())
                else -> MemoryHttpResponse(200, JSONObject().put("data", JSONArray().put(
                    JSONObject().put("id", id2).put("content", JSONObject().put("title", "Sunucu").put("detail", "Yeni").toString())
                )).toString())
            }
        }
        val result = engine(transport).sync("https://example.test", session, emptyList(),
            listOf(PendingMemory(id1, "Yerel", "Gönder", 1L)))
        assertTrue(result.pendingOutbox.isEmpty())
        assertEquals(1, result.uploaded)
        assertEquals(1, result.downloaded)
        assertEquals(MemoryItem("Senkronize hafıza".replace("Senkronize hafıza", "Sunucu"), "Yeni", id2), result.memories.single())
    }

    @Test
    fun conflictKeepsPendingLocalRecord() {
        val transport = FakeTransport { method, _, _, _ ->
            if (method == "POST") MemoryHttpResponse(409, "{}")
            else MemoryHttpResponse(200, JSONObject().put("data", JSONArray()).toString())
        }
        val pending = PendingMemory(id1, "Yerel", "Korunmalı", 1L)
        val result = engine(transport).sync("https://example.test", session,
            listOf(MemoryItem("Yerel", "Korunmalı", id1)), listOf(pending))
        assertEquals(listOf(pending), result.pendingOutbox)
        assertEquals(1, result.conflicts)
    }

    @Test
    fun unauthorizedRequestRefreshesSessionAndRetriesOnce() {
        var posts = 0
        val transport = FakeTransport { method, _, token, body ->
            if (method == "POST" && posts++ == 0) MemoryHttpResponse(401, "{}")
            else if (method == "POST") MemoryHttpResponse(200,
                JSONObject().put("data", JSONObject().put("id", JSONObject(body!!).getString("id"))).toString())
            else MemoryHttpResponse(200, JSONObject().put("data", JSONArray()).toString())
        }
        var persisted: LalaSession? = null
        val result = engine(transport, persisted = { persisted = it; true }).sync(
            "https://example.test", session, emptyList(), listOf(PendingMemory(id1, "Başlık", "Detay", 1L)))
        assertEquals(renewed, result.session)
        assertEquals(renewed, persisted)
        assertTrue(result.pendingOutbox.isEmpty())
        assertEquals(2, posts)
    }

    @Test
    fun failedSessionPersistenceStopsRetryAndKeepsCallerStateUntouched() {
        val transport = FakeTransport { _, _, _, _ -> MemoryHttpResponse(401, "{}") }
        var refreshCalls = 0
        val sync = MemorySyncEngine(transport, { refreshCalls++; renewed }, { false })
        var failed = false
        try {
            sync.sync("https://example.test", session, emptyList(),
                listOf(PendingMemory(id1, "Başlık", "Detay", 1L)))
        } catch (_: IllegalStateException) { failed = true }
        assertTrue(failed)
        assertEquals(1, refreshCalls)
    }

    @Test
    fun conflictingDownloadedUuidDoesNotOverwriteLocalMemory() {
        val local = MemoryItem("Yerel başlık", "Yerel ayrıntı", id1)
        val transport = FakeTransport { _, _, _, _ ->
            MemoryHttpResponse(200, JSONObject().put("data", JSONArray().put(
                JSONObject().put("id", id1).put("content",
                    JSONObject().put("title", "Sunucu başlık").put("detail", "Sunucu ayrıntı").toString())
            )).toString())
        }
        val result = engine(transport).sync("https://example.test", session, listOf(local), emptyList())
        assertEquals(listOf(local), result.memories)
        assertEquals(1, result.conflicts)
        assertFalse(result.memories.any { it.title == "Sunucu başlık" })
    }


    @Test
    fun legacyV1RowsRestoreAsUpserts() {
        val encoder = java.util.Base64.getUrlEncoder().withoutPadding()
        fun field(value: String) = encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
        val legacy = "LALA_OUTBOX_V1\n${field("legacy-id")}|${field("Başlık")}|${field("Ayrıntı")}|123"
        assertEquals(
            listOf(PendingMemory("legacy-id", "Başlık", "Ayrıntı", 123L, MemoryOperation.UPSERT)),
            MemoryOutbox.deserialize(legacy)
        )
    }

    @Test
    fun deleteOperationRoundTripsInV2Format() {
        val operations = listOf(
            PendingMemory("upsert", "Başlık", "Ayrıntı", 1L),
            PendingMemory("deleted", "", "", 2L, MemoryOperation.DELETE)
        )
        assertEquals(operations, MemoryOutbox.deserialize(MemoryOutbox.serialize(operations)))
    }

    @Test
    fun newerDeleteReplacesPendingUpsertForSameUuid() {
        val upsert = PendingMemory("same", "Not", "Metin", 1L)
        val delete = PendingMemory("same", "", "", 2L, MemoryOperation.DELETE)
        assertEquals(listOf(delete), MemoryOutbox.enqueue(listOf(upsert), delete))
    }

    @Test
    fun acknowledgementOfOldSnapshotDoesNotRemoveNewerOperation() {
        val old = PendingMemory("same", "Not", "Metin", 1L)
        val newer = PendingMemory("same", "", "", 2L, MemoryOperation.DELETE)
        assertEquals(listOf(newer), MemoryOutbox.acknowledge(listOf(newer), old))
    }
    private fun engine(transport: MemorySyncTransport, persisted: (LalaSession) -> Boolean = { true }) =
        MemorySyncEngine(transport, { renewed }, persisted)

    private class FakeTransport(
        private val responder: (String, String, String, String?) -> MemoryHttpResponse
    ) : MemorySyncTransport {
        override fun execute(baseUrl: String, method: String, path: String, accessToken: String, body: String?) =
            responder(method, path, accessToken, body)
    }
}
