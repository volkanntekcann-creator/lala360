package com.lala360.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryBackupTest {
    private val firstId = "00000000-0000-0000-0000-000000000001"
    private val secondId = "00000000-0000-0000-0000-000000000002"

    @Test
    fun turkishAndEmojiMemoriesRoundTripWithPendingOutbox() {
        val memories = listOf(MemoryItem("Bade'nin doğum günü", "14 Mayıs 🎂", firstId))
        val pending = listOf(PendingMemory(firstId, memories[0].title, memories[0].detail, 1234L))
        val encoded = MemoryBackup.encode(memories, pending, 999L)
        val decoded = MemoryBackup.decode(encoded)
        assertEquals(memories, decoded.memories)
        assertEquals(pending, decoded.pendingOutbox)
    }

    @Test
    fun sameUuidAndSameContentIsSkippedAsDuplicate() {
        val local = listOf(MemoryItem("Renk", "Mavi", firstId))
        val incoming = MemoryBackupData(local, emptyList())
        val result = MemoryBackup.merge(local, emptyList(), incoming)
        assertEquals(local, result.memories)
        assertEquals(0, result.memoriesAdded)
        assertEquals(1, result.memoriesSkippedAsDuplicates)
    }

    @Test
    fun sameUuidWithDifferentContentKeepsLocalAndReportsConflict() {
        val local = listOf(MemoryItem("Renk", "Mavi", firstId))
        val incoming = MemoryBackupData(listOf(MemoryItem("Renk", "Kırmızı", firstId)), emptyList())
        val result = MemoryBackup.merge(local, emptyList(), incoming)
        assertEquals(local, result.memories)
        assertEquals(listOf(firstId), result.conflictingMemoryIds)
    }

    @Test
    fun newMemoriesAreAddedWithoutReplacingLocalRecords() {
        val local = listOf(MemoryItem("Yerel", "Korunur", firstId))
        val incoming = MemoryBackupData(listOf(MemoryItem("Yeni", "Eklendi", secondId)), emptyList())
        val result = MemoryBackup.merge(local, emptyList(), incoming)
        assertEquals(listOf(firstId, secondId), result.memories.map { it.id })
        assertEquals(1, result.memoriesAdded)
    }

    @Test
    fun existingOutboxIdsAreNotDuplicatedAndNewPendingRecordsAreAdded() {
        val localMemory = MemoryItem("Yerel", "Bekliyor", firstId)
        val importedMemory = MemoryItem("İçe aktarılan", "Bekliyor", secondId)
        val localPending = listOf(PendingMemory(firstId, localMemory.title, localMemory.detail, 10L))
        val importedPending = listOf(
            PendingMemory(firstId, localMemory.title, localMemory.detail, 11L),
            PendingMemory(secondId, importedMemory.title, importedMemory.detail, 12L)
        )
        val result = MemoryBackup.merge(listOf(localMemory), localPending,
            MemoryBackupData(listOf(localMemory, importedMemory), importedPending))
        assertEquals(2, result.pendingOutbox.size)
        assertEquals(1, result.pendingAdded)
        assertEquals(1, result.pendingSkipped)
    }

    @Test
    fun pendingOutboxNeverExceedsFiveHundredRecords() {
        val localMemories = (0 until MemoryOutbox.MAX_PENDING_RECORDS).map {
            val id = uuidFor(it + 1)
            MemoryItem("Başlık $it", "Ayrıntı $it", id)
        }
        val localPending = localMemories.mapIndexed { index, item ->
            PendingMemory(item.id, item.title, item.detail, index.toLong())
        }
        val extra = MemoryItem("Fazla", "Kayıt", uuidFor(1000))
        val result = MemoryBackup.merge(localMemories, localPending,
            MemoryBackupData(listOf(extra), listOf(PendingMemory(extra.id, extra.title, extra.detail, 1000L))))
        assertEquals(MemoryOutbox.MAX_PENDING_RECORDS, result.pendingOutbox.size)
        assertEquals(1, result.pendingOverflow)
    }

    @Test
    fun memoryCountLimitIsEnforcedOnExportAndRestore() {
        val tooMany = (0..MemoryBackup.MAX_MEMORY_RECORDS).map { index ->
            MemoryItem("Başlık $index", "Ayrıntı $index", uuidFor(index + 1))
        }
        var exportRejected = false
        try {
            MemoryBackup.encode(tooMany, emptyList())
        } catch (_: IllegalArgumentException) {
            exportRejected = true
        }
        assertTrue(exportRejected)

        val local = tooMany.dropLast(1)
        val incoming = MemoryBackupData(listOf(tooMany.last()), emptyList())
        var restoreRejected = false
        try {
            MemoryBackup.merge(local, emptyList(), incoming)
        } catch (_: IllegalArgumentException) {
            restoreRejected = true
        }
        assertTrue(restoreRejected)
        assertEquals(MemoryBackup.MAX_MEMORY_RECORDS, local.size)
    }

    @Test
    fun malformedOrUnsupportedBackupIsRejected() {
        val valid = MemoryBackup.encode(listOf(MemoryItem("Başlık", "Ayrıntı", firstId)), emptyList())
        val unsupported = JSONObject(valid).put("schemaVersion", 99).toString()
        assertRejected(unsupported)
        assertRejected("{not-json")
        assertRejected(JSONObject(valid).put("memories", org.json.JSONArray().put(
            JSONObject().put("id", "not-a-uuid").put("title", "Başlık").put("detail", "Ayrıntı")
        )).toString())
    }

    @Test
    fun exportedBackupContainsNoGatewayOrTokenSecrets() {
        val encoded = MemoryBackup.encode(listOf(MemoryItem("Not", "Gizli olmayan içerik", firstId)), emptyList())
        assertFalse(encoded.contains("client_token"))
        assertFalse(encoded.contains("gateway_url"))
        assertFalse(encoded.contains("api_key"))
        assertTrue(encoded.contains("Gizli olmayan içerik"))
    }

    @Test
    fun backupLargerThanFiveMegabytesIsRejected() {
        val oversized = " ".repeat(MemoryBackup.MAX_FILE_BYTES + 1)
        assertRejected(oversized)
    }

    private fun assertRejected(raw: String) {
        var rejected = false
        try { MemoryBackup.decode(raw) } catch (_: Exception) { rejected = true }
        assertTrue("Expected invalid backup to be rejected", rejected)
    }

    private fun uuidFor(value: Int): String =
        "00000000-0000-0000-0000-" + value.toString().padStart(12, '0')

    @Test
    fun legacyBackupPendingRowsDefaultToUpsert() {
        val raw = """{"format":"lala360-memory-backup","schemaVersion":1,"exportedAtEpochMs":1,"memories":[{"id":"00000000-0000-0000-0000-000000000001","title":"Başlık","detail":"Ayrıntı"}],"pendingOutbox":[{"id":"00000000-0000-0000-0000-000000000001","title":"Başlık","detail":"Ayrıntı","queuedAtEpochMs":2}]}"""
        val decoded = MemoryBackup.decode(raw)
        assertEquals(MemoryOperation.UPSERT, decoded.pendingOutbox.single().operation)
    }

    @Test
    fun deleteTombstoneSurvivesBackupWithoutDeletedContent() {
        val id = "00000000-0000-0000-0000-000000000002"
        val tombstone = PendingMemory(id, "", "", 5L, MemoryOperation.DELETE)
        val decoded = MemoryBackup.decode(MemoryBackup.encode(emptyList(), listOf(tombstone)))
        assertEquals(listOf(tombstone), decoded.pendingOutbox)
    }

    @Test
    fun importedDeleteTombstoneRemovesLocalMemoryAndReplacesPendingUpsert() {
        val id = firstId
        val localMemory = MemoryItem("Eski not", "Silinmiş olmalı", id)
        val localUpsert = PendingMemory(id, "Eski not", "Silinmiş olmalı", 1L)
        val incomingDelete = PendingMemory(id, "", "", 2L, MemoryOperation.DELETE)
        val merged = MemoryBackup.merge(
            listOf(localMemory),
            listOf(localUpsert),
            MemoryBackupData(emptyList(), listOf(incomingDelete))
        )
        assertTrue(merged.memories.isEmpty())
        assertEquals(listOf(incomingDelete), merged.pendingOutbox)
    }
}
