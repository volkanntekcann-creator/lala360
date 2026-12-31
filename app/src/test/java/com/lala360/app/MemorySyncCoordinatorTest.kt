package com.lala360.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

class MemorySyncCoordinatorTest {
    private data class StubResponse(
        val status: Int,
        val body: String = """{"data":{}}""",
        val onResponse: (() -> Unit)? = null
    )

    private class FakeStore(
        var boundId: String? = "user-a",
        var queue: String = "[]",
        var local: List<MemoryItem> = emptyList(),
        var failOutboxWrite: Boolean = false,
        var failMemoryWrite: Boolean = false
    ) : MemorySyncStore {
        var beforeAckCommit: (() -> Unit)? = null
        var beforeMemoryCommit: (() -> Unit)? = null

        override fun boundUserId() = boundId
        override fun readOutbox() = queue
        override fun acknowledgeOutbox(operationIds: List<String>): Boolean = synchronized(this) {
            val current = decodeMemoryOutbox(queue)
            if (!current.isValid || failOutboxWrite) return@synchronized false
            val remaining = operationIds.fold(current.entries) { entries, operationId ->
                acknowledgeMemoryMutation(entries, operationId)
            }
            beforeAckCommit?.invoke()
            queue = encodeMemoryOutbox(remaining)
            true
        }

        fun enqueueConcurrently(entry: MemoryOutboxEntry) = synchronized(this) {
            val current = decodeMemoryOutbox(queue)
            check(current.isValid)
            queue = encodeMemoryOutbox(current.entries + entry)
        }

        override fun mergeRemoteMemories(remote: List<MemoryItem>): List<MemoryItem>? =
            synchronized(this) {
                if (failMemoryWrite) return@synchronized null
                val merged = (local + remote).distinctBy { it.id }
                beforeMemoryCommit?.invoke()
                local = merged
                merged
            }

        fun addLocalMemoryConcurrently(memory: MemoryItem) = synchronized(this) {
            local = (local + memory).distinctBy { it.id }
        }
    }

    private class RecordingConnection(
        url: URL,
        private val response: StubResponse,
        private val requests: MutableList<String>
    ) : HttpURLConnection(url) {
        private val requestBody = ByteArrayOutputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getOutputStream(): OutputStream = requestBody
        override fun getResponseCode(): Int {
            requests += "${requestMethod}:${url.path}"
            response.onResponse?.invoke()
            return response.status
        }
        override fun getInputStream() = ByteArrayInputStream(response.body.toByteArray(Charsets.UTF_8))
        override fun getErrorStream() =
            if (response.status !in 200..299) ByteArrayInputStream(response.body.toByteArray(Charsets.UTF_8))
            else null
    }

    private fun session(userId: String = "user-a") =
        AuthSession("synthetic-access", "synthetic-refresh", 999999L, userId)

    private fun entry(
        id: String,
        operationId: String,
        operation: MemoryMutationType,
        createdAt: Long = 1L
    ) = MemoryOutboxEntry(
        operationId, id, operation,
        if (operation == MemoryMutationType.DELETE) "" else "Synthetic title",
        if (operation == MemoryMutationType.DELETE) "" else "Synthetic detail",
        createdAt
    )

    private fun coordinator(
        store: FakeStore,
        responses: MutableList<StubResponse>,
        requests: MutableList<String>
    ) = MemorySyncCoordinator(
        store = store,
        apiBaseUrl = "https://lala360.test",
        apiFactory = { base ->
            AuthApi(base, connectionFactory = { url ->
                check(responses.isNotEmpty()) { "Unexpected HTTP request: $url" }
                RecordingConnection(url, responses.removeAt(0), requests)
            })
        }
    )

    @Test fun accountMismatchFailsBeforeAnyNetworkRequest() = runBlocking {
        val store = FakeStore(boundId = "different-user")
        val requests = mutableListOf<String>()
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { coordinator(store, mutableListOf(), requests).sync(session(), true, true) }
        }
        assertTrue(error.message.orEmpty().contains("farklı bir Google hesabına"))
        assertTrue(requests.isEmpty())
        assertEquals("[]", store.queue)
    }

    @Test fun consentOffSendsDeleteButNeverUploadsUpsert() = runBlocking {
        val store = FakeStore(queue = encodeMemoryOutbox(listOf(
            entry("memory-upsert", "upsert-op", MemoryMutationType.UPSERT, 1L),
            entry("memory-delete", "delete-op", MemoryMutationType.DELETE, 2L)
        )))
        val requests = mutableListOf<String>()
        val responses = mutableListOf(StubResponse(200, """{"data":{"deleted":true}}"""))

        coordinator(store, responses, requests).sync(session(), includeUploads = false, fetchRemote = false)

        assertEquals(listOf("DELETE:/v1/memories/memory-delete"), requests)
        assertEquals(listOf("upsert-op"), decodeMemoryOutbox(store.queue).entries.map { it.operationId })
    }

    @Test fun concurrentDeleteCreatedDuringRequestSurvivesOldUpsertAcknowledgement() = runBlocking {
        val upsert = entry("memory-race", "old-upsert", MemoryMutationType.UPSERT)
        val store = FakeStore(queue = encodeMemoryOutbox(listOf(upsert)))
        val requests = mutableListOf<String>()
        val response = StubResponse(200, """{"data":{"id":"memory-race"}}""") {
            store.queue = encodeMemoryOutbox(listOf(
                entry("memory-race", "new-delete", MemoryMutationType.DELETE, 2L)
            ))
        }

        coordinator(store, mutableListOf(response), requests)
            .sync(session(), includeUploads = true, fetchRemote = false)

        val remaining = decodeMemoryOutbox(store.queue).entries
        assertEquals(1, remaining.size)
        assertEquals("new-delete", remaining.single().operationId)
        assertEquals(MemoryMutationType.DELETE, remaining.single().operation)
    }

    @Test fun concurrentEnqueueCannotBeOverwrittenByAcknowledgementCommit() = runBlocking {
        val store = FakeStore(queue = encodeMemoryOutbox(listOf(
            entry("memory-old", "old-op", MemoryMutationType.UPSERT)
        )))
        val requests = mutableListOf<String>()
        val responses = mutableListOf(StubResponse(200, """{"data":{"id":"memory-old"}}"""))
        val writerStarted = java.util.concurrent.CountDownLatch(1)
        var writer: Thread? = null
        store.beforeAckCommit = {
            writer = Thread {
                writerStarted.countDown()
                store.enqueueConcurrently(entry("memory-new", "new-op", MemoryMutationType.UPSERT, 2L))
            }.also { it.start() }
            check(writerStarted.await(2, java.util.concurrent.TimeUnit.SECONDS))
        }

        coordinator(store, responses, requests).sync(session(), true, false)
        writer?.join(2000)

        assertFalse(writer?.isAlive == true)
        val remaining = decodeMemoryOutbox(store.queue).entries
        assertEquals(listOf("new-op"), remaining.map { it.operationId })
    }

    @Test fun concurrentLocalMemoryWriteCannotBeOverwrittenByRemoteMerge() = runBlocking {
        val localOriginal = MemoryItem("Local", "Original", "local-original")
        val remote = MemoryItem("Remote", "From server", "remote-memory")
        val concurrentLocal = MemoryItem("Concurrent", "Added during merge", "local-concurrent")
        val store = FakeStore(local = listOf(localOriginal))
        val requests = mutableListOf<String>()
        val responses = mutableListOf(StubResponse(
            200,
            """{"data":{"memories":[{"id":"remote-memory","content":"{\\"title\\":\\"Remote\\",\\"detail\\":\\"From server\\"}"}]}}"""
        ))
        val writerStarted = java.util.concurrent.CountDownLatch(1)
        var writer: Thread? = null
        store.beforeMemoryCommit = {
            writer = Thread {
                writerStarted.countDown()
                store.addLocalMemoryConcurrently(concurrentLocal)
            }.also { it.start() }
            check(writerStarted.await(2, java.util.concurrent.TimeUnit.SECONDS))
        }

        coordinator(store, responses, requests).sync(session(), true, true)
        writer?.join(2000)

        assertFalse(writer?.isAlive == true)
        assertEquals(
            setOf(localOriginal.id, remote.id, concurrentLocal.id),
            store.local.map { it.id }.toSet()
        )
    }

    @Test fun partialNetworkFailureLeavesEntireDurableQueueForReplay() = runBlocking {
        val entries = listOf(
            entry("memory-a", "op-a", MemoryMutationType.UPSERT, 1L),
            entry("memory-b", "op-b", MemoryMutationType.UPSERT, 2L)
        )
        val before = encodeMemoryOutbox(entries)
        val store = FakeStore(queue = before)
        val requests = mutableListOf<String>()
        val responses = mutableListOf(
            StubResponse(200, """{"data":{"id":"memory-a"}}"""),
            StubResponse(503, """{"error":{"code":"TEMPORARY_UNAVAILABLE"}}""")
        )

        assertThrows(AuthApiException::class.java) {
            runBlocking { coordinator(store, responses, requests).sync(session(), true, false) }
        }

        assertEquals(before, store.queue)
        assertEquals(listOf("POST:/v1/memories", "POST:/v1/memories"), requests)
        assertEquals(listOf("op-a", "op-b"), decodeMemoryOutbox(store.queue).entries.map { it.operationId })
    }

    @Test fun persistenceFailureDoesNotReportQueueAsAcknowledgedOrEraseIt() = runBlocking {
        val before = encodeMemoryOutbox(listOf(
            entry("memory-a", "op-a", MemoryMutationType.UPSERT)
        ))
        val store = FakeStore(queue = before, failOutboxWrite = true)
        val requests = mutableListOf<String>()
        val responses = mutableListOf(StubResponse(200, """{"data":{"id":"memory-a"}}"""))

        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { coordinator(store, responses, requests).sync(session(), true, false) }
        }

        assertTrue(error.message.orEmpty().contains("kuyruğu güncellenemedi"))
        assertEquals(before, store.queue)
        assertFalse(decodeMemoryOutbox(store.queue).entries.isEmpty())
        assertEquals(1, requests.size)
    }

    @Test fun remoteMergePersistenceFailureIsReported() = runBlocking {
        val store = FakeStore(failMemoryWrite = true)
        val requests = mutableListOf<String>()
        val responses = mutableListOf(StubResponse(
            200,
            """{"data":{"memories":[{"id":"remote-memory","title":"Remote","detail":"From server"}]}}"""
        ))

        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { coordinator(store, responses, requests).sync(session(), true, true) }
        }

        assertTrue(error.message.orEmpty().contains("telefona kaydedilemedi"))
        assertTrue(store.local.isEmpty())
    }
}
