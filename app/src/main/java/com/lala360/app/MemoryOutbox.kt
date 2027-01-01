package com.lala360.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class MemoryMutationType { UPSERT, DELETE }
internal data class MemoryOutboxEntry(
    val operationId: String,
    val memoryId: String,
    val operation: MemoryMutationType,
    val title: String,
    val detail: String,
    val createdAtMillis: Long,
    /** Blank means this legacy/offline mutation is not safe to assign to any account. */
    val ownerUserId: String = ""
)
internal data class MemoryOutboxDecodeResult(val entries: List<MemoryOutboxEntry>, val isValid: Boolean)

internal fun decodeMemoryOutbox(serialized: String?): MemoryOutboxDecodeResult {
    val source = serialized?.takeIf { it.isNotBlank() } ?: "[]"
    return try {
        val array = JSONArray(source)
        val entries = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val operation = MemoryMutationType.valueOf(item.getString("operation"))
            val operationId = item.getString("operationId").trim()
            val memoryId = item.getString("memoryId").trim()
            require(operationId.isNotBlank() && memoryId.isNotBlank())
            MemoryOutboxEntry(operationId, memoryId, operation,
                if (operation == MemoryMutationType.DELETE) "" else item.optString("title"),
                if (operation == MemoryMutationType.DELETE) "" else item.optString("detail"),
                item.getLong("createdAtMillis"),
                item.opt("ownerUserId")?.takeUnless { it == JSONObject.NULL }?.toString()?.trim().orEmpty())
        }
        MemoryOutboxDecodeResult(entries, true)
    } catch (_: Exception) {
        MemoryOutboxDecodeResult(emptyList(), false)
    }
}

private val memoryOutboxOrder = compareBy<MemoryOutboxEntry> { it.createdAtMillis }.thenBy { it.operationId }

private fun sameMemoryScope(entry: MemoryOutboxEntry, ownerUserId: String, memoryId: String): Boolean =
    entry.ownerUserId == ownerUserId && entry.memoryId == memoryId

internal fun enqueueMemoryMutation(
    current: List<MemoryOutboxEntry>,
    item: MemoryItem,
    operation: MemoryMutationType,
    createdAtMillis: Long,
    operationId: String = UUID.randomUUID().toString(),
    ownerUserId: String? = null
): List<MemoryOutboxEntry> {
    val explicitOwner = ownerUserId?.trim()?.takeIf { it.isNotBlank() }
        ?: item.ownerUserId.trim().takeIf { it.isNotBlank() }
    val existingOwners = current.filter { it.memoryId == item.id }.map { it.ownerUserId }.distinct()
    // An offline mutation may inherit an owner only when the note has exactly one
    // existing owner. Ambiguous legacy/account collisions stay unowned and isolated.
    val resolvedOwner = explicitOwner ?: existingOwners.singleOrNull().orEmpty()
    val next = MemoryOutboxEntry(
        operationId, item.id, operation,
        if (operation == MemoryMutationType.DELETE) "" else item.title,
        if (operation == MemoryMutationType.DELETE) "" else item.detail,
        createdAtMillis,
        resolvedOwner
    )
    // Ownerless legacy entries are immutable history: never deduplicate or rewrite them.
    // New ownerless operations remain local and are appended without claiming old entries.
    if (resolvedOwner.isBlank()) {
        // Preserve all legacy ownerless records. An existing ownerless tombstone remains terminal.
        val hasOwnerlessDelete = current.any {
            sameMemoryScope(it, "", item.id) && it.operation == MemoryMutationType.DELETE
        }
        return if (hasOwnerlessDelete) current else current + next
    }
    val scoped = current.filter { sameMemoryScope(it, resolvedOwner, item.id) }
    val existingDelete = scoped.filter { it.operation == MemoryMutationType.DELETE }
        .maxWithOrNull(memoryOutboxOrder)
    // A pending tombstone is terminal. Keep one deterministic tombstone and scrub
    // every same-account duplicate UPSERT without touching another account or note.
    if (existingDelete != null) {
        return current.filterNot { sameMemoryScope(it, resolvedOwner, item.id) } + existingDelete
    }
    return current.filterNot { sameMemoryScope(it, resolvedOwner, item.id) } + next
}

internal fun encodeMemoryOutbox(entries: List<MemoryOutboxEntry>): String {
    val array = JSONArray()
    entries.forEach { entry ->
        array.put(JSONObject().put("operationId", entry.operationId).put("memoryId", entry.memoryId)
            .put("operation", entry.operation.name).put("title", entry.title).put("detail", entry.detail)
            .put("createdAtMillis", entry.createdAtMillis)
            .put("ownerUserId", entry.ownerUserId))
    }
    return array.toString()
}

/**
 * Removes an outbox entry only after the server confirms that exact operation.
 * A late acknowledgement for an older operation must never discard a newer
 * mutation (especially a DELETE tombstone) for the same memory.
 */
internal fun acknowledgeMemoryMutation(
    current: List<MemoryOutboxEntry>,
    acknowledged: MemoryOutboxEntry
): List<MemoryOutboxEntry> {
    if (acknowledged.operationId.isBlank() || acknowledged.memoryId.isBlank()) return current
    val exact = current.singleOrNull {
        it.operationId == acknowledged.operationId &&
            it.ownerUserId == acknowledged.ownerUserId &&
            it.memoryId == acknowledged.memoryId &&
            it.operation == acknowledged.operation
    } ?: return current
    return current.filterNot { entry ->
        entry.operationId == exact.operationId &&
            entry.ownerUserId == exact.ownerUserId &&
            entry.memoryId == exact.memoryId ||
            (entry.operation == MemoryMutationType.UPSERT &&
                sameMemoryScope(entry, exact.ownerUserId, exact.memoryId) &&
                memoryOutboxOrder.compare(entry, exact) <= 0)
    }
}

/** Compatibility helper resolves the exact operation before applying scoped cleanup. */
internal fun acknowledgeMemoryMutation(
    current: List<MemoryOutboxEntry>,
    acknowledgedOperationId: String
): List<MemoryOutboxEntry> {
    if (acknowledgedOperationId.isBlank()) return current
    val acknowledged = current.singleOrNull { it.operationId == acknowledgedOperationId } ?: return current
    return acknowledgeMemoryMutation(current, acknowledged)
}

/** Only explicitly account-bound mutations may be sent to the authenticated server. */
internal fun pendingMemoryMutationsForUser(
    entries: List<MemoryOutboxEntry>,
    userId: String,
    allowUpserts: Boolean = true
): List<MemoryOutboxEntry> {
    if (userId.isBlank()) return emptyList()
    return entries.filter {
        it.ownerUserId == userId && (allowUpserts || it.operation == MemoryMutationType.DELETE)
    }.sortedWith(memoryOutboxOrder)
}


/** Returns one exact, account-owned pending operation; DELETE wins over any stale UPSERT for that memory. */
internal fun findPendingMemoryMutation(
    entries: List<MemoryOutboxEntry>,
    operationId: String,
    activeUserId: String,
    expectedOperation: MemoryMutationType
): MemoryOutboxEntry? {
    if (operationId.isBlank() || activeUserId.isBlank()) return null
    val selected = entries.singleOrNull {
        it.operationId == operationId &&
            it.ownerUserId == activeUserId &&
            it.operation == expectedOperation
    } ?: return null
    if (expectedOperation == MemoryMutationType.UPSERT && entries.any {
            it.ownerUserId == activeUserId &&
                it.memoryId == selected.memoryId &&
                it.operation == MemoryMutationType.DELETE
        }) return null
    return selected
}

/** Immutable account-scoped snapshot shown before any pending UPSERT is transferred. */
internal data class MemoryTransferPreview(
    val ownerUserId: String,
    val operationIds: List<String>,
    val entries: List<MemoryOutboxEntry>
) {
    val oldestCreatedAtMillis: Long get() = entries.minOf { it.createdAtMillis }
    val newestCreatedAtMillis: Long get() = entries.maxOf { it.createdAtMillis }
}

/** Only active-account UPSERTs are visible in the transfer preview. */
internal fun createMemoryTransferPreview(
    entries: List<MemoryOutboxEntry>,
    activeUserId: String
): MemoryTransferPreview? {
    if (activeUserId.isBlank()) return null
    val deletedMemoryIds = entries.filter {
        it.ownerUserId == activeUserId && it.operation == MemoryMutationType.DELETE
    }.mapTo(mutableSetOf()) { it.memoryId }
    // Legacy/corrupt queues may contain multiple UPSERTs for one memory. Show only
    // the newest operation; any pending DELETE suppresses every UPSERT for that memory.
    val pending = entries.filter {
        it.ownerUserId == activeUserId && it.operation == MemoryMutationType.UPSERT
    }.groupBy { it.memoryId }.values.mapNotNull { sameMemory ->
        if (sameMemory.any { it.memoryId in deletedMemoryIds }) null
        else sameMemory.maxWithOrNull(memoryOutboxOrder)
    }.sortedWith(compareBy<MemoryOutboxEntry> { it.createdAtMillis }.thenBy { it.operationId })
    if (pending.isEmpty()) return null
    return MemoryTransferPreview(activeUserId, pending.map { it.operationId }, pending)
}

/**
 * Revalidates the preview against current local state. New operations are deliberately
 * excluded; every operation the user approved must still exist unchanged and be owned
 * by the same active account.
 */
internal fun validateMemoryTransferApproval(
    current: List<MemoryOutboxEntry>,
    preview: MemoryTransferPreview,
    activeUserId: String
): List<MemoryOutboxEntry>? {
    if (activeUserId.isBlank() || activeUserId != preview.ownerUserId) return null
    if (preview.operationIds.isEmpty() || preview.operationIds.distinct().size != preview.operationIds.size) return null
    val deletedMemoryIds = current.filter {
        it.ownerUserId == activeUserId && it.operation == MemoryMutationType.DELETE
    }.mapTo(mutableSetOf()) { it.memoryId }
    val currentLatestOperationIds = current.filter {
        it.ownerUserId == activeUserId && it.operation == MemoryMutationType.UPSERT
    }.groupBy { it.memoryId }.values.mapNotNull { sameMemory ->
        if (sameMemory.any { it.memoryId in deletedMemoryIds }) null
        else sameMemory.maxWithOrNull(compareBy<MemoryOutboxEntry> { it.createdAtMillis }.thenBy { it.operationId })?.operationId
    }.toSet()
    val byId = current.associateBy { it.operationId }
    val selected = preview.operationIds.map { operationId ->
        val entry = byId[operationId] ?: return null
        if (entry.ownerUserId != activeUserId || entry.operation != MemoryMutationType.UPSERT) return null
        if (entry.operationId !in currentLatestOperationIds) return null
        entry
    }
    if (selected.size != preview.entries.size) return null
    if (selected.zip(preview.entries).any { (currentEntry, approvedEntry) ->
            currentEntry.operationId != approvedEntry.operationId ||
                currentEntry.memoryId != approvedEntry.memoryId ||
                currentEntry.title != approvedEntry.title ||
                currentEntry.detail != approvedEntry.detail ||
                currentEntry.createdAtMillis != approvedEntry.createdAtMillis
        }) return null
    return selected
}

/** Local cancellation only: remove the selected pending UPSERT; never enqueue DELETE. */
internal fun cancelPendingMemoryTransfer(
    current: List<MemoryOutboxEntry>,
    operationId: String,
    activeUserId: String
): List<MemoryOutboxEntry> {
    if (operationId.isBlank() || activeUserId.isBlank()) return current
    val selected = current.singleOrNull {
        it.operationId == operationId &&
            it.ownerUserId == activeUserId &&
            it.operation == MemoryMutationType.UPSERT
    } ?: return current
    return current.filterNot { entry ->
        (entry.operationId == selected.operationId &&
            sameMemoryScope(entry, activeUserId, selected.memoryId)) ||
            (entry.operation == MemoryMutationType.UPSERT &&
                sameMemoryScope(entry, activeUserId, selected.memoryId) &&
                memoryOutboxOrder.compare(entry, selected) <= 0)
    }
}

internal data class MemoryTransferLoopResult(
    val acknowledgedOperationIds: List<String>,
    val failedOperationId: String? = null,
    val stoppedForAccountChange: Boolean = false
)

/** Sends the approved snapshot only; stops on the first send/ACK failure. */
internal suspend fun transferApprovedMemoryMutations(
    approved: List<MemoryOutboxEntry>,
    ownerUserId: String,
    activeUserId: () -> String?,
    revalidate: (MemoryOutboxEntry) -> MemoryOutboxEntry?,
    send: suspend (MemoryOutboxEntry) -> Unit,
    acknowledge: (MemoryOutboxEntry) -> Boolean
): MemoryTransferLoopResult {
    val acknowledged = mutableListOf<String>()
    for (approvedEntry in approved) {
        if (activeUserId() != ownerUserId) return MemoryTransferLoopResult(acknowledged, stoppedForAccountChange = true)
        val selected = revalidate(approvedEntry) ?: break
        try {
            send(selected)
        } catch (_: Exception) {
            return MemoryTransferLoopResult(acknowledged, failedOperationId = selected.operationId)
        }
        if (!acknowledge(selected)) return MemoryTransferLoopResult(acknowledged, failedOperationId = selected.operationId)
        acknowledged += selected.operationId
    }
    return MemoryTransferLoopResult(acknowledged)
}
