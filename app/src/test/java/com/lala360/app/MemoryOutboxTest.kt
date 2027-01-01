package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryOutboxTest {
    @Test fun pendingUpsertSurvivesSerializationAndReload() {
        val memory = MemoryItem("Tercih", "Kahve", "memory-1")
        val queued = enqueueMemoryMutation(emptyList(), memory, MemoryMutationType.UPSERT, 123L, "op-1")
        val reloaded = decodeMemoryOutbox(encodeMemoryOutbox(queued))
        assertTrue(reloaded.isValid)
        assertEquals(queued, reloaded.entries)
    }

    @Test fun latestMutationReplacesOlderOperationForSameMemory() {
        val memory = MemoryItem("Tercih", "Çay", "memory-1")
        val first = enqueueMemoryMutation(emptyList(), memory.copy(detail = "Kahve"), MemoryMutationType.UPSERT, 100L, "op-1")
        val second = enqueueMemoryMutation(first, memory, MemoryMutationType.UPSERT, 200L, "op-2")
        assertEquals(1, second.size)
        assertEquals("op-2", second.single().operationId)
        assertEquals("Çay", second.single().detail)
    }

    @Test fun deleteReplacesPendingUpsertWithTombstone() {
        val memory = MemoryItem("Önemli", "Sentetik not", "memory-2")
        val upsert = enqueueMemoryMutation(emptyList(), memory, MemoryMutationType.UPSERT, 100L, "op-1")
        val deleted = enqueueMemoryMutation(upsert, memory, MemoryMutationType.DELETE, 200L, "op-2")
        assertEquals(1, deleted.size)
        assertEquals(MemoryMutationType.DELETE, deleted.single().operation)
        assertEquals("memory-2", deleted.single().memoryId)
    }

    @Test fun deleteTombstoneDoesNotPersistDeletedContent() {
        val memory = MemoryItem("Gizli başlık", "Özel ayrıntı", "memory-private")
        val deleted = enqueueMemoryMutation(
            emptyList(), memory, MemoryMutationType.DELETE, 200L, "delete-private"
        )
        val serialized = encodeMemoryOutbox(deleted)
        assertFalse(serialized.contains("Gizli başlık"))
        assertFalse(serialized.contains("Özel ayrıntı"))
        val restored = decodeMemoryOutbox(serialized)
        assertTrue(restored.isValid)
        assertEquals("", restored.entries.single().title)
        assertEquals("", restored.entries.single().detail)
    }

    @Test fun delayedUpsertCannotReplaceDeleteTombstone() {
        val memory = MemoryItem("Not", "Eski içerik", "memory-terminal")
        val deleted = enqueueMemoryMutation(
            emptyList(), memory, MemoryMutationType.DELETE, 200L, "delete-terminal"
        )
        val delayedUpsert = enqueueMemoryMutation(
            deleted, memory.copy(detail = "Geri gelmemeli"),
            MemoryMutationType.UPSERT, 100L, "stale-upsert"
        )
        assertEquals(deleted, delayedUpsert)
        assertEquals(MemoryMutationType.DELETE, delayedUpsert.single().operation)
        assertEquals("delete-terminal", delayedUpsert.single().operationId)
    }

    @Test fun legacyDeleteQueueContentIsScrubbedWhenDecoded() {
        val legacy = """[{"operationId":"delete-old","memoryId":"memory-old","operation":"DELETE","title":"Eski özel başlık","detail":"Eski özel ayrıntı","createdAtMillis":10}]"""
        val decoded = decodeMemoryOutbox(legacy)
        assertTrue(decoded.isValid)
        assertEquals("", decoded.entries.single().title)
        assertEquals("", decoded.entries.single().detail)
    }

    @Test fun malformedQueueIsRejected() {
        val decoded = decodeMemoryOutbox("{invalid")
        assertFalse(decoded.isValid)
        assertTrue(decoded.entries.isEmpty())
    }

    @Test fun unrelatedMemoryOperationsRemainQueued() {
        val first = MemoryItem("A", "Bir", "memory-a")
        val second = MemoryItem("B", "İki", "memory-b")
        val queue = enqueueMemoryMutation(
            enqueueMemoryMutation(emptyList(), first, MemoryMutationType.UPSERT, 1L, "op-a"),
            second, MemoryMutationType.DELETE, 2L, "op-b")
        assertEquals(listOf("memory-a", "memory-b"), queue.map { it.memoryId })
    }

    @Test fun consentOffQueuesOnlyDeletesForRemoteDelivery() {
        val upsert = enqueueMemoryMutation(
            emptyList(), MemoryItem("Synthetic", "Private note", "memory-upsert"),
            MemoryMutationType.UPSERT, 1L, "upsert-op"
        )
        val mixed = enqueueMemoryMutation(
            upsert, MemoryItem("Synthetic delete", "Private note", "memory-delete"),
            MemoryMutationType.DELETE, 2L, "delete-op"
        )

        val pending = pendingMemoryMutations(mixed, includeUploads = false)
        assertEquals(listOf("memory-delete"), pending.map { it.memoryId })
        assertEquals(listOf(MemoryMutationType.DELETE), pending.map { it.operation })
    }

    @Test fun consentOnQueuesBothUpsertsAndDeletes() {
        val upsert = enqueueMemoryMutation(
            emptyList(), MemoryItem("Synthetic", "Private note", "memory-upsert"),
            MemoryMutationType.UPSERT, 1L, "upsert-op"
        )
        val mixed = enqueueMemoryMutation(
            upsert, MemoryItem("Synthetic delete", "Private note", "memory-delete"),
            MemoryMutationType.DELETE, 2L, "delete-op"
        )

        val pending = pendingMemoryMutations(mixed, includeUploads = true)
        assertEquals(listOf("memory-upsert", "memory-delete"), pending.map { it.memoryId })
    }

    @Test fun deleteTombstoneRemainsUntilItsExactOperationIsAcknowledged() {
        val memory = MemoryItem("Gizli", "Silinecek not", "memory-delete")
        val pendingDelete = enqueueMemoryMutation(
            emptyList(), memory, MemoryMutationType.DELETE, 200L, "delete-op"
        )

        assertEquals(pendingDelete, acknowledgeMemoryMutation(pendingDelete, ""))
        assertEquals(pendingDelete, acknowledgeMemoryMutation(pendingDelete, "other-op"))
        assertTrue(acknowledgeMemoryMutation(pendingDelete, "delete-op").isEmpty())
    }

    @Test fun lateAcknowledgementCannotRemoveNewerMutationForSameMemory() {
        val memory = MemoryItem("Tercih", "Eski", "memory-1")
        val older = enqueueMemoryMutation(
            emptyList(), memory, MemoryMutationType.UPSERT, 100L, "old-op"
        )
        val newerDelete = enqueueMemoryMutation(
            older, memory, MemoryMutationType.DELETE, 200L, "delete-op"
        )

        val afterLateAck = acknowledgeMemoryMutation(newerDelete, "old-op")
        assertEquals(1, afterLateAck.size)
        assertEquals("delete-op", afterLateAck.single().operationId)
        assertEquals(MemoryMutationType.DELETE, afterLateAck.single().operation)
    }

    @Test fun acknowledgingOneMemoryKeepsOtherPendingOperations() {
        val first = MemoryItem("A", "Bir", "memory-a")
        val second = MemoryItem("B", "İki", "memory-b")
        val queue = enqueueMemoryMutation(
            enqueueMemoryMutation(emptyList(), first, MemoryMutationType.DELETE, 1L, "op-a"),
            second, MemoryMutationType.UPSERT, 2L, "op-b"
        )

        val remaining = acknowledgeMemoryMutation(queue, "op-a")
        assertEquals(listOf("op-b"), remaining.map { it.operationId })
    }

    @Test fun lateAcknowledgementCannotRemoveNewerUpsertCreatedDuringNetworkRequest() {
        val memory = MemoryItem("Tercih", "Eski değer", "memory-race-upsert")
        val requestSnapshot = enqueueMemoryMutation(
            emptyList(), memory, MemoryMutationType.UPSERT, 100L, "request-op"
        )
        // Simulate a local edit while the request for request-op is still in flight.
        val latestQueue = enqueueMemoryMutation(
            requestSnapshot, memory.copy(detail = "Yeni değer"),
            MemoryMutationType.UPSERT, 200L, "newer-op"
        )

        val acknowledged = listOf("request-op")
        val remaining = acknowledged.fold(latestQueue) { current, operationId ->
            acknowledgeMemoryMutation(current, operationId)
        }

        assertEquals(1, remaining.size)
        assertEquals("newer-op", remaining.single().operationId)
        assertEquals("Yeni değer", remaining.single().detail)
    }

    @Test fun batchAcknowledgementAppliedToLatestQueuePreservesConcurrentDelete() {
        val memory = MemoryItem("Not", "Eski içerik", "memory-race-delete")
        val requestSnapshot = enqueueMemoryMutation(
            emptyList(), memory, MemoryMutationType.UPSERT, 100L, "inflight-upsert"
        )
        // A user deletion arrives after the sync snapshot was sent.
        val latestQueue = enqueueMemoryMutation(
            requestSnapshot, memory, MemoryMutationType.DELETE, 200L, "concurrent-delete"
        )

        val remaining = listOf("inflight-upsert").fold(latestQueue) { current, operationId ->
            acknowledgeMemoryMutation(current, operationId)
        }

        assertEquals(1, remaining.size)
        assertEquals("concurrent-delete", remaining.single().operationId)
        assertEquals(MemoryMutationType.DELETE, remaining.single().operation)
        assertEquals("", remaining.single().title)
        assertEquals("", remaining.single().detail)
    }
}
