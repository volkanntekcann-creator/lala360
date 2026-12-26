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
}
