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
}
