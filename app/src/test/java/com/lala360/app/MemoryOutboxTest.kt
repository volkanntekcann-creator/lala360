package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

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
        assertEquals(listOf("op-1", "op-2"), second.map { it.operationId })
        assertEquals("Kahve", second.first().detail)
        assertEquals("Çay", second.last().detail)
    }

    @Test fun deleteReplacesPendingUpsertWithTombstone() {
        val memory = MemoryItem("Önemli", "Sentetik not", "memory-2")
        val upsert = enqueueMemoryMutation(emptyList(), memory, MemoryMutationType.UPSERT, 100L, "op-1")
        val deleted = enqueueMemoryMutation(upsert, memory, MemoryMutationType.DELETE, 200L, "op-2")
        assertEquals(listOf(MemoryMutationType.UPSERT, MemoryMutationType.DELETE), deleted.map { it.operation })
        assertEquals("memory-2", deleted.last().memoryId)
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
    @Test fun accountOwnershipSurvivesSerializationAndFiltersOtherAccounts() {
        val first = MemoryItem("A", "Bir", "memory-a")
        val second = MemoryItem("B", "İki", "memory-b")
        val queue = enqueueMemoryMutation(
            emptyList(), first, MemoryMutationType.UPSERT, 1L, "op-a", "google-user-a"
        ) + enqueueMemoryMutation(
            emptyList(), second, MemoryMutationType.DELETE, 2L, "op-b", "google-user-b"
        )
        val decoded = decodeMemoryOutbox(encodeMemoryOutbox(queue))
        assertTrue(decoded.isValid)
        assertEquals(listOf("google-user-a"), pendingMemoryMutationsForUser(decoded.entries, "google-user-a").map { it.ownerUserId })
        assertEquals(listOf("op-b"), pendingMemoryMutationsForUser(decoded.entries, "google-user-b").map { it.operationId })
        assertTrue(pendingMemoryMutationsForUser(decoded.entries, "unknown-user").isEmpty())
    }

    @Test fun legacyUnownedMutationIsNeverImplicitlyAssignedToLoggedInAccount() {
        val memory = MemoryItem("Eski", "Cihazda kalan not", "memory-legacy")
        val unowned = enqueueMemoryMutation(emptyList(), memory, MemoryMutationType.UPSERT, 1L, "legacy-op")
        val restored = decodeMemoryOutbox(encodeMemoryOutbox(unowned))
        assertTrue(restored.isValid)
        assertEquals("", restored.entries.single().ownerUserId)
        assertTrue(pendingMemoryMutationsForUser(restored.entries, "new-account").isEmpty())
    }

    @Test fun offlineDeleteRetainsPreviouslyBoundAccountOwner() {
        val memory = MemoryItem("Not", "Hesaba bağlı", "memory-owner")
        val upsert = enqueueMemoryMutation(
            emptyList(), memory, MemoryMutationType.UPSERT, 1L, "upsert-op", "account-a"
        )
        val deletedWhileSignedOut = enqueueMemoryMutation(
            upsert, memory, MemoryMutationType.DELETE, 2L, "delete-op"
        )
        assertEquals("account-a", deletedWhileSignedOut.single().ownerUserId)
        assertEquals(MemoryMutationType.DELETE, deletedWhileSignedOut.single().operation)
    }

    @Test fun explicitMutationByAnotherSignedInAccountKeepsFirstAccountsOperation() {
        val memory = MemoryItem("Not", "Güncel", "memory-owner")
        val first = enqueueMemoryMutation(
            emptyList(), memory, MemoryMutationType.UPSERT, 1L, "op-a", "account-a"
        )
        val second = enqueueMemoryMutation(
            first, memory, MemoryMutationType.UPSERT, 2L, "op-b", "account-b"
        )
        assertEquals(listOf("op-a", "op-b"), second.map { it.operationId })
        assertEquals("op-a", pendingMemoryMutationsForUser(second, "account-a").single().operationId)
        assertEquals("op-b", pendingMemoryMutationsForUser(second, "account-b").single().operationId)
    }

    @Test fun deletionCanSyncWhenAiMemoryConsentIsOff() {
        val owned = MemoryItem("Not", "Açıklama", "m-delete", "account-a")
        val upsert = enqueueMemoryMutation(emptyList(), owned, MemoryMutationType.UPSERT, 1L)
        val delete = enqueueMemoryMutation(upsert, owned, MemoryMutationType.DELETE, 2L)
        val pending = pendingMemoryMutationsForUser(delete, "account-a", allowUpserts = false)
        assertEquals(1, pending.size)
        assertEquals(MemoryMutationType.DELETE, pending.single().operation)
    }

    @Test fun unownedLegacyDeleteIsNeverAssignedToTheCurrentAccount() {
        val legacy = MemoryItem("Eski not", "Sahibi bilinmiyor", "legacy-delete")
        val queued = enqueueMemoryMutation(
            emptyList(), legacy, MemoryMutationType.DELETE, 10L, "legacy-delete-op"
        )
        assertEquals("", queued.single().ownerUserId)
        assertTrue(pendingMemoryMutationsForUser(queued, "current-account", allowUpserts = false).isEmpty())
    }

    @Test fun consentOffSyncSelectionKeepsOwnedDeletesAndExcludesEveryUpsert() {
        val ownedUpsert = MemoryItem("Yeni", "Gönderilmemeli", "owned-upsert", "account-a")
        val ownedDelete = MemoryItem("Eski", "Silinecek", "owned-delete", "account-a")
        val queue = listOf(
            enqueueMemoryMutation(emptyList(), ownedUpsert, MemoryMutationType.UPSERT, 1L, "upsert", "account-a").single(),
            enqueueMemoryMutation(emptyList(), ownedDelete, MemoryMutationType.DELETE, 2L, "delete", "account-a").single()
        )
        val pending = pendingMemoryMutationsForUser(queue, "account-a", allowUpserts = false)
        assertEquals(listOf("delete"), pending.map { it.operationId })
        assertEquals(MemoryMutationType.DELETE, pending.single().operation)
    }


}


class MemoryTransferApprovalTest {
    private fun entry(
        operationId: String,
        user: String = "account-a",
        type: MemoryMutationType = MemoryMutationType.UPSERT,
        createdAt: Long = 100L,
        title: String = operationId
    ) = MemoryOutboxEntry(operationId, "memory-$operationId", type, title, "detail-$operationId", createdAt, user)

    @Test fun previewCountsOnlyActiveAccountUpserts() {
        val preview = createMemoryTransferPreview(
            listOf(entry("a"), entry("b", "account-b"), entry("c", type = MemoryMutationType.DELETE), entry("legacy", "")),
            "account-a"
        )
        assertEquals(listOf("a"), preview?.operationIds)
    }

    @Test fun previewDoesNotRevealOtherAccountsOrOwnerlessNotes() {
        val preview = createMemoryTransferPreview(listOf(entry("secret", "account-b"), entry("legacy", "")), "account-a")
        assertTrue(preview == null)
    }

    @Test fun previewDateRangeUsesEarliestAndLatestPendingNoteDates() {
        val preview = createMemoryTransferPreview(listOf(entry("new", createdAt = 900L), entry("old", createdAt = 100L)), "account-a")!!
        assertEquals(100L, preview.oldestCreatedAtMillis)
        assertEquals(900L, preview.newestCreatedAtMillis)
    }

    @Test fun approvalIsBoundToExactOperationIds() {
        val current = listOf(entry("one"), entry("two"))
        val preview = createMemoryTransferPreview(current, "account-a")!!
        assertEquals(listOf("one", "two"), validateMemoryTransferApproval(current, preview, "account-a")?.map { it.operationId })
    }

    @Test fun approvalIsRejectedAfterAccountSwitch() {
        val current = listOf(entry("one"))
        val preview = createMemoryTransferPreview(current, "account-a")!!
        assertTrue(validateMemoryTransferApproval(current, preview, "account-b") == null)
    }

    @Test fun approvalIsRejectedIfAnApprovedOperationDisappears() {
        val preview = createMemoryTransferPreview(listOf(entry("one"), entry("two")), "account-a")!!
        assertTrue(validateMemoryTransferApproval(listOf(entry("one")), preview, "account-a") == null)
    }

    @Test fun noteAddedAfterPreviewIsNotIncludedInApprovedOperationSet() {
        val preview = createMemoryTransferPreview(listOf(entry("one")), "account-a")!!
        val current = listOf(entry("one"), entry("added-later", createdAt = 200L))
        val approved = validateMemoryTransferApproval(current, preview, "account-a")!!
        assertEquals(listOf("one"), approved.map { it.operationId })
    }

    @Test fun changedApprovedNoteCannotBeTransferredUnderOldPreview() {
        val preview = createMemoryTransferPreview(listOf(entry("one")), "account-a")!!
        val changed = entry("one", title = "changed")
        assertTrue(validateMemoryTransferApproval(listOf(changed), preview, "account-a") == null)
    }

    @Test fun decliningPreviewLeavesEveryOutboxEntryUntouched() {
        val current = listOf(entry("one"), entry("two"))
        val before = encodeMemoryOutbox(current)
        createMemoryTransferPreview(current, "account-a")
        assertEquals(before, encodeMemoryOutbox(current))
    }

    @Test fun localCancelRemovesOnlySelectedAccountOwnedPendingUpsert() {
        val current = listOf(entry("one"), entry("two"), entry("other", "account-b"))
        val result = cancelPendingMemoryTransfer(current, "one", "account-a")
        assertEquals(listOf("two", "other"), result.map { it.operationId })
    }

    @Test fun localCancelNeverCreatesServerDeleteOrRemovesAnotherAccountEntry() {
        val current = listOf(entry("one"), entry("other", "account-b"))
        val result = cancelPendingMemoryTransfer(current, "one", "account-a")
        assertTrue(result.none { it.operation == MemoryMutationType.DELETE })
        assertEquals("other", result.single().operationId)
    }

    @Test fun failedTransferRetainsOutboxUntilExactServerAcknowledgement() {
        val current = listOf(entry("one"), entry("two"))
        assertEquals(current, acknowledgeMemoryMutation(current, "failed-operation"))
        assertEquals(listOf("two"), acknowledgeMemoryMutation(current, "one").map { it.operationId })
    }

    @Test fun sequentialApprovalKeepsRemainingSnapshotItemsValidAfterExactAcknowledgement() {
        val original = listOf(entry("one"), entry("two"))
        val preview = createMemoryTransferPreview(original, "account-a")!!
        val afterFirstAck = acknowledgeMemoryMutation(original, "one")
        val secondOnly = preview.copy(operationIds = listOf("two"), entries = listOf(preview.entries[1]))
        val selected = validateMemoryTransferApproval(afterFirstAck, secondOnly, "account-a")
        assertEquals(listOf("two"), selected?.map { it.operationId })
    }

    @Test fun newNoteAutoSendSelectsOnlyItsOperationAndLeavesOlderBacklogQueued() {
        val olderBacklog = entry("older-backlog", createdAt = 10L)
        val newNote = entry("new-note", createdAt = 20L)
        val queue = listOf(olderBacklog, newNote)
        val selected = findPendingMemoryMutation(queue, "new-note", "account-a", MemoryMutationType.UPSERT)
        assertEquals("new-note", selected?.operationId)
        val afterSuccess = acknowledgeMemoryMutation(queue, selected!!.operationId)
        assertEquals(listOf("older-backlog"), afterSuccess.map { it.operationId })
    }

    @Test fun acknowledgeNewestUpsertClearsOlderDuplicatesAndLeavesPreviewEmpty() {
        val older = MemoryOutboxEntry("old-op", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val newest = MemoryOutboxEntry("new-op", "same-memory", MemoryMutationType.UPSERT, "new", "new", 20L, "account-a")
        val remaining = acknowledgeMemoryMutation(listOf(older, newest), newest)
        assertTrue(remaining.isEmpty())
        assertTrue(createMemoryTransferPreview(remaining, "account-a") == null)
    }

    @Test fun cancelNewestUpsertClearsOlderDuplicatesAndLeavesPreviewEmpty() {
        val older = MemoryOutboxEntry("old-op", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val newest = MemoryOutboxEntry("new-op", "same-memory", MemoryMutationType.UPSERT, "new", "new", 20L, "account-a")
        val remaining = cancelPendingMemoryTransfer(listOf(older, newest), "new-op", "account-a")
        assertTrue(remaining.isEmpty())
        assertTrue(createMemoryTransferPreview(remaining, "account-a") == null)
    }

    @Test fun deleteAcknowledgementClearsOlderUpsertsForSameAccountAndMemory() {
        val older = MemoryOutboxEntry("old-upsert", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val delete = MemoryOutboxEntry("delete-op", "same-memory", MemoryMutationType.DELETE, "", "", 20L, "account-a")
        val otherNote = MemoryOutboxEntry("other-note", "other-memory", MemoryMutationType.UPSERT, "keep", "keep", 30L, "account-a")
        val remaining = acknowledgeMemoryMutation(listOf(older, delete, otherNote), delete)
        assertEquals(listOf("other-note"), remaining.map { it.operationId })
        assertTrue(createMemoryTransferPreview(remaining, "account-a")?.operationIds == listOf("other-note"))
    }

    @Test fun enqueueDeduplicatesOnlySameAccountAndSameMemory() {
        val oldA = MemoryOutboxEntry("old-a", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val duplicateA = MemoryOutboxEntry("dup-a", "same-memory", MemoryMutationType.UPSERT, "dup", "dup", 11L, "account-a")
        val otherAccount = MemoryOutboxEntry("other-account", "same-memory", MemoryMutationType.UPSERT, "b", "b", 12L, "account-b")
        val otherNote = MemoryOutboxEntry("other-note", "other-memory", MemoryMutationType.UPSERT, "c", "c", 13L, "account-a")
        val memory = MemoryItem("Current", "Current detail", "same-memory", "account-a")
        val result = enqueueMemoryMutation(
            listOf(oldA, duplicateA, otherAccount, otherNote),
            memory, MemoryMutationType.UPSERT, 20L, "new-a", "account-a"
        )
        assertEquals(listOf("other-account", "other-note", "new-a"), result.map { it.operationId })
    }

    @Test fun cancelCleanupPreservesOtherAccountAndOtherMemory() {
        val oldA = MemoryOutboxEntry("old-a", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val newestA = MemoryOutboxEntry("new-a", "same-memory", MemoryMutationType.UPSERT, "new", "new", 20L, "account-a")
        val otherAccount = MemoryOutboxEntry("other-account", "same-memory", MemoryMutationType.UPSERT, "b", "b", 10L, "account-b")
        val otherNote = MemoryOutboxEntry("other-note", "different-memory", MemoryMutationType.UPSERT, "c", "c", 10L, "account-a")
        val remaining = cancelPendingMemoryTransfer(
            listOf(oldA, newestA, otherAccount, otherNote), "new-a", "account-a"
        )
        assertEquals(listOf("other-account", "other-note"), remaining.map { it.operationId })
    }

    @Test fun acknowledgingOlderUpsertKeepsNewerMutationForSameMemory() {
        val older = MemoryOutboxEntry("old-op", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val newer = MemoryOutboxEntry("new-op", "same-memory", MemoryMutationType.UPSERT, "new", "new", 20L, "account-a")
        val remaining = acknowledgeMemoryMutation(listOf(older, newer), older)
        assertEquals(listOf("new-op"), remaining.map { it.operationId })
    }

    @Test fun sameTimestampDuplicateSelectionUsesOperationIdDeterministically() {
        val first = MemoryOutboxEntry("op-a", "same-memory", MemoryMutationType.UPSERT, "a", "a", 50L, "account-a")
        val last = MemoryOutboxEntry("op-z", "same-memory", MemoryMutationType.UPSERT, "z", "z", 50L, "account-a")
        val preview = createMemoryTransferPreview(listOf(first, last), "account-a")!!
        assertEquals(listOf("op-z"), preview.operationIds)
        val remaining = acknowledgeMemoryMutation(listOf(first, last), last)
        assertTrue(remaining.isEmpty())
    }

    @Test fun acknowledgementDoesNotRemoveAnotherAccountOrAnotherNoteDuplicates() {
        val acknowledged = MemoryOutboxEntry("ack", "same-memory", MemoryMutationType.UPSERT, "a", "a", 20L, "account-a")
        val oldA = MemoryOutboxEntry("old-a", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val otherAccount = MemoryOutboxEntry("other-account", "same-memory", MemoryMutationType.UPSERT, "b", "b", 10L, "account-b")
        val otherNote = MemoryOutboxEntry("other-note", "different-memory", MemoryMutationType.UPSERT, "c", "c", 10L, "account-a")
        val remaining = acknowledgeMemoryMutation(listOf(oldA, acknowledged, otherAccount, otherNote), acknowledged)
        assertEquals(listOf("other-account", "other-note"), remaining.map { it.operationId })
    }

    @Test fun enqueueAgainstPendingDeleteScrubsSameScopeUpsertsButKeepsOtherAccount() {
        val oldA = MemoryOutboxEntry("old-a", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val delete = MemoryOutboxEntry("delete-a", "same-memory", MemoryMutationType.DELETE, "", "", 20L, "account-a")
        val otherAccount = MemoryOutboxEntry("other-account", "same-memory", MemoryMutationType.UPSERT, "b", "b", 10L, "account-b")
        val memory = MemoryItem("Late", "Must not return", "same-memory", "account-a")
        val result = enqueueMemoryMutation(
            listOf(oldA, delete, otherAccount), memory, MemoryMutationType.UPSERT, 30L, "late-upsert", "account-a"
        )
        assertEquals(listOf("other-account", "delete-a"), result.map { it.operationId })
    }

    @Test fun pendingDeletePreventsPreviewOrApprovalOfSameMemoryUpsert() {
        val upsert = entry("upsert", createdAt = 10L).copy(memoryId = "same-memory")
        val delete = entry("delete", type = MemoryMutationType.DELETE, createdAt = 20L).copy(memoryId = "same-memory")
        val queue = listOf(upsert, delete)
        assertTrue(createMemoryTransferPreview(queue, "account-a") == null)
        val stalePreview = MemoryTransferPreview("account-a", listOf("upsert"), listOf(upsert))
        assertTrue(validateMemoryTransferApproval(queue, stalePreview, "account-a") == null)
        assertTrue(findPendingMemoryMutation(queue, "upsert", "account-a", MemoryMutationType.UPSERT) == null)
    }

    @Test fun duplicateUpsertsPreviewOnlyNewestAndRejectStaleSnapshot() {
        val older = entry("older", createdAt = 10L).copy(memoryId = "same-memory")
        val newer = entry("newer", createdAt = 20L).copy(memoryId = "same-memory")
        val preview = createMemoryTransferPreview(listOf(older, newer), "account-a")!!
        assertEquals(listOf("newer"), preview.operationIds)
        assertEquals(listOf("newer"), validateMemoryTransferApproval(listOf(older, newer), preview, "account-a")?.map { it.operationId })
        val oldSnapshot = createMemoryTransferPreview(listOf(older), "account-a")!!
        assertTrue(validateMemoryTransferApproval(listOf(older, newer), oldSnapshot, "account-a") == null)
    }

    @Test fun transferLoopAcknowledgesFirstAndLeavesFailedAndLaterOperationsQueued() = runBlocking {
        val approved = listOf(entry("one"), entry("two", createdAt = 200L), entry("three", createdAt = 300L))
        val queued = approved.toMutableList()
        val sent = mutableListOf<String>()
        val result = transferApprovedMemoryMutations(
            approved, "account-a", { "account-a" },
            revalidate = { candidate -> queued.singleOrNull { it.operationId == candidate.operationId } },
            send = { candidate -> sent += candidate.operationId; if (candidate.operationId == "two") error("network failure") },
            acknowledge = { candidate -> queued.removeAll { it.operationId == candidate.operationId } }
        )
        assertEquals(listOf("one", "two"), sent)
        assertEquals(listOf("one"), result.acknowledgedOperationIds)
        assertEquals("two", result.failedOperationId)
        assertEquals(listOf("two", "three"), queued.map { it.operationId })
    }

    @Test fun transferLoopStopsAfterAccountChangesAndDoesNotSendNextOperation() = runBlocking {
        val approved = listOf(entry("one"), entry("two", createdAt = 200L))
        val queued = approved.toMutableList()
        var activeUser = "account-a"
        val sent = mutableListOf<String>()
        val result = transferApprovedMemoryMutations(
            approved, "account-a", { activeUser },
            revalidate = { candidate -> queued.singleOrNull { it.operationId == candidate.operationId } },
            send = { candidate -> sent += candidate.operationId; activeUser = "account-b" },
            acknowledge = { candidate -> queued.removeAll { it.operationId == candidate.operationId } }
        )
        assertEquals(listOf("one"), sent)
        assertEquals(listOf("one"), result.acknowledgedOperationIds)
        assertTrue(result.stoppedForAccountChange)
        assertEquals(listOf("two"), queued.map { it.operationId })
    }

    @Test fun transferLoopDoesNotAcknowledgeServerErrorResponse() = runBlocking {
        val approved = listOf(entry("one"), entry("two", createdAt = 200L))
        val queued = approved.toMutableList()
        val sent = mutableListOf<String>()
        val result = transferApprovedMemoryMutations(
            approved, "account-a", { "account-a" },
            revalidate = { candidate -> queued.singleOrNull { it.operationId == candidate.operationId } },
            send = { candidate -> sent += candidate.operationId; error("HTTP 500") },
            acknowledge = { candidate -> queued.removeAll { it.operationId == candidate.operationId } }
        )
        assertEquals(listOf("one"), sent)
        assertTrue(result.acknowledgedOperationIds.isEmpty())
        assertEquals("one", result.failedOperationId)
        assertEquals(listOf("one", "two"), queued.map { it.operationId })
    }

    @Test fun cancelOfOlderPreviewPreservesNewerUpsertForSameMemory() {
        val older = MemoryOutboxEntry("old-preview", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val newer = MemoryOutboxEntry("newer-mutation", "same-memory", MemoryMutationType.UPSERT, "new", "new", 20L, "account-a")
        val stalePreview = createMemoryTransferPreview(listOf(older), "account-a")!!
        val remaining = cancelPendingMemoryTransfer(
            listOf(older, newer), stalePreview.operationIds.single(), "account-a"
        )
        assertEquals(listOf("newer-mutation"), remaining.map { it.operationId })
    }

    @Test fun deleteAcknowledgementPreservesNewerUpsertForSameMemory() {
        val older = MemoryOutboxEntry("old-upsert", "same-memory", MemoryMutationType.UPSERT, "old", "old", 10L, "account-a")
        val delete = MemoryOutboxEntry("delete-op", "same-memory", MemoryMutationType.DELETE, "", "", 20L, "account-a")
        val newer = MemoryOutboxEntry("new-upsert", "same-memory", MemoryMutationType.UPSERT, "new", "new", 30L, "account-a")
        val remaining = acknowledgeMemoryMutation(listOf(older, delete, newer), delete)
        assertEquals(listOf("new-upsert"), remaining.map { it.operationId })
    }

    @Test fun ownerlessEntriesRemainUnchangedAcrossEnqueueAcknowledgementAndCancellation() {
        val legacy = MemoryOutboxEntry("legacy-unowned", "same-memory", MemoryMutationType.UPSERT, "legacy", "legacy", 1L, "")
        val owned = MemoryOutboxEntry("owned-ack", "same-memory", MemoryMutationType.UPSERT, "owned", "owned", 2L, "account-a")
        val ownerlessItem = MemoryItem("Offline", "Local only", "same-memory")
        val afterEnqueue = enqueueMemoryMutation(
            listOf(legacy, owned), ownerlessItem, MemoryMutationType.UPSERT, 3L, "new-unowned"
        )
        assertEquals(legacy, afterEnqueue.first())
        assertEquals("new-unowned", afterEnqueue.last().operationId)
        val afterAck = acknowledgeMemoryMutation(afterEnqueue, owned)
        assertTrue(afterAck.contains(legacy))
        assertTrue(afterAck.any { it.operationId == "new-unowned" && it.ownerUserId.isBlank() })
        val cancellable = MemoryOutboxEntry("owned-cancel", "same-memory", MemoryMutationType.UPSERT, "owned", "owned", 4L, "account-a")
        val afterCancel = cancelPendingMemoryTransfer(afterAck + cancellable, "owned-cancel", "account-a")
        assertTrue(afterCancel.contains(legacy))
        assertTrue(afterCancel.any { it.operationId == "new-unowned" && it.ownerUserId.isBlank() })
    }
}
