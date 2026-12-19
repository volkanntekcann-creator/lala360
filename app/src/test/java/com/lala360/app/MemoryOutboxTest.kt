package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class MemoryOutboxTest {
    @Test
    fun enqueuePersistsTheExactTurkishDraftAndTimestamp() {
        val item = MemoryItem("memory-1", "Bade'nin doğum günü", "14 Mayıs 🎂")
        val queued = MemoryOutbox.enqueue(emptyList(), item, 1234L)

        assertEquals(
            listOf(PendingMemory("memory-1", "Bade'nin doğum günü", "14 Mayıs 🎂", 1234L)),
            queued
        )
    }

    @Test
    fun retryingTheSameIdDoesNotCreateDuplicateOutboxEntries() {
        val item = MemoryItem("memory-1", "Başlık", "Ayrıntı")
        val first = MemoryOutbox.enqueue(emptyList(), item, 100L)
        val retried = MemoryOutbox.enqueue(first, item, 200L)

        assertEquals(first, retried)
        assertEquals(1, retried.size)
    }

    @Test
    fun acknowledgementRemovesOnlyTheAcknowledgedRecord() {
        val first = PendingMemory("one", "Bir", "1", 10L)
        val second = PendingMemory("two", "İki", "2", 20L)

        assertEquals(listOf(second), MemoryOutbox.acknowledge(listOf(first, second), "one"))
    }

    @Test
    fun unknownAcknowledgementDoesNotDiscardPendingRecords() {
        val pending = listOf(PendingMemory("one", "Başlık", "Ayrıntı", 10L))

        assertEquals(pending, MemoryOutbox.acknowledge(pending, "missing"))
    }

    @Test
    fun enqueueDoesNotMutateTheExistingQueue() {
        val existing = listOf(PendingMemory("one", "Başlık", "Ayrıntı", 10L))
        val updated = MemoryOutbox.enqueue(existing, MemoryItem("two", "İki", "Detay"), 20L)

        assertEquals(1, existing.size)
        assertEquals(2, updated.size)
        assertNotSame(existing, updated)
    }
}
