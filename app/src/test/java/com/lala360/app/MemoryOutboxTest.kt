package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryOutboxTest {
    @Test
    fun enqueuePreservesTurkishAndEmojiPayload() {
        val item = PendingMemory("memory-1", "Bade'nin doğum günü", "14 Mayıs 🎂", 1234L)
        val queued = MemoryOutbox.enqueue(emptyList(), item)
        assertEquals(item, queued.single())
    }

    @Test
    fun retryingTheSameUuidDoesNotCreateDuplicateEntries() {
        val item = PendingMemory("same-uuid", "Başlık", "Ayrıntı", 100L)
        val first = MemoryOutbox.enqueue(emptyList(), item)
        val retried = MemoryOutbox.enqueue(first, item.copy(queuedAtEpochMs = 200L))
        assertEquals(first, retried)
        assertEquals(1, retried.size)
    }

    @Test
    fun queueHasABoundedMaximumAndPreservesExistingRecords() {
        val full = (0 until MemoryOutbox.MAX_PENDING_RECORDS).map {
            PendingMemory("id-$it", "Başlık", "Ayrıntı", it.toLong())
        }
        val attempted = MemoryOutbox.enqueue(
            full,
            PendingMemory("overflow", "Yeni", "Kayıt", 999L)
        )
        assertEquals(MemoryOutbox.MAX_PENDING_RECORDS, attempted.size)
        assertEquals(full, attempted)
    }

    @Test
    fun serializedQueueCanBeRestoredAfterAppRestart() {
        val beforeRestart = listOf(
            PendingMemory("id-1", "Bade", "14 Mayıs 🎂", 123L),
            PendingMemory("id-2", "Şehir", "Eskişehir", 456L)
        )
        val persistedText = MemoryOutbox.serialize(beforeRestart)
        val afterRestart = MemoryOutbox.deserialize(persistedText)
        assertEquals(beforeRestart, afterRestart)
    }

    @Test
    fun malformedRowDoesNotDiscardOtherPersistedRecords() {
        val persisted = MemoryOutbox.serialize(listOf(
            PendingMemory("good-1", "Bir", "Sağlam kayıt", 10L),
            PendingMemory("good-2", "İki", "Diğer kayıt", 20L)
        ))
        val lines = persisted.lines()
        val damaged = listOf(lines[0], lines[1], "%%%|broken|row|timestamp", lines[2]).joinToString("\n")
        val restored = MemoryOutbox.deserialize(damaged)
        assertEquals(listOf("good-1", "good-2"), restored.map { it.id })
    }

    @Test
    fun acknowledgementRemovesOnlyTheAcknowledgedRecord() {
        val first = PendingMemory("one", "Bir", "1", 10L)
        val second = PendingMemory("two", "İki", "2", 20L)
        assertEquals(listOf(second), MemoryOutbox.acknowledge(listOf(first, second), first))
    }

    @Test
    fun unknownAcknowledgementDoesNotDiscardPendingRecords() {
        val pending = listOf(PendingMemory("one", "Başlık", "Ayrıntı", 10L))
        assertEquals(pending, MemoryOutbox.acknowledge(pending, PendingMemory("missing", "Başlık", "Ayrıntı", 20L)))
    }

    @Test
    fun enqueueDoesNotMutateExistingQueue() {
        val existing = listOf(PendingMemory("one", "Başlık", "Ayrıntı", 10L))
        val updated = MemoryOutbox.enqueue(existing, PendingMemory("two", "İki", "Detay", 20L))
        assertEquals(1, existing.size)
        assertEquals(2, updated.size)
        assertNotSame(existing, updated)
        assertTrue(updated.last().id == "two")
    }

    @Test
    fun fullQueueShowsErrorAndPreservesDraftText() {
        val full = (0 until MemoryOutbox.MAX_PENDING_RECORDS).map {
            PendingMemory("id-$it", "Başlık", "Ayrıntı", it.toLong())
        }
        val originalTitle = "Önemli not"
        val originalDetail = "Bu metin kaybolmamalı"
        val rejected = MemoryOutbox.enqueue(
            full,
            PendingMemory("overflow", originalTitle, originalDetail, 999L)
        )
        val draft = applyMemoryDraftSaveResult(originalTitle, originalDetail, rejected.size > full.size)
        assertEquals(full, rejected)
        assertEquals(originalTitle, draft.title)
        assertEquals(originalDetail, draft.detail)
        assertTrue(draft.showError)
    }

    @Test
    fun successfulSaveClearsDraftAndError() {
        val draft = applyMemoryDraftSaveResult("Başlık", "Ayrıntı", true)
        assertEquals("", draft.title)
        assertEquals("", draft.detail)
        assertTrue(!draft.showError)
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

    @Test
    fun delayedUpsertCannotReplaceExistingDeleteTombstone() {
        val delete = PendingMemory("same", "", "", 2L, MemoryOperation.DELETE)
        val delayedUpsert = PendingMemory("same", "Eski", "Geri yüklenmemeli", 1L, MemoryOperation.UPSERT)
        assertEquals(listOf(delete), MemoryOutbox.enqueue(listOf(delete), delayedUpsert))
    }
}
