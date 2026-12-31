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

internal fun enqueueMemoryMutation(
    current: List<MemoryOutboxEntry>,
    item: MemoryItem,
    operation: MemoryMutationType,
    createdAtMillis: Long,
    operationId: String = UUID.randomUUID().toString(),
    ownerUserId: String? = null
): List<MemoryOutboxEntry> {
    val existing = current.firstOrNull { it.memoryId == item.id }
    // A DELETE tombstone is terminal: stale or delayed UPSERTs cannot resurrect it.
    if (existing?.operation == MemoryMutationType.DELETE) return current
    val next = MemoryOutboxEntry(
        operationId, item.id, operation,
        if (operation == MemoryMutationType.DELETE) "" else item.title,
        if (operation == MemoryMutationType.DELETE) "" else item.detail,
        createdAtMillis,
        ownerUserId?.trim()?.takeIf { it.isNotBlank() }
            ?: item.ownerUserId.trim().takeIf { it.isNotBlank() }
            ?: existing?.ownerUserId.orEmpty()
    )
    return current.filterNot { it.memoryId == item.id } + next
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
    acknowledgedOperationId: String
): List<MemoryOutboxEntry> {
    if (acknowledgedOperationId.isBlank()) return current
    return current.filterNot { it.operationId == acknowledgedOperationId }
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
    }.sortedBy { it.createdAtMillis }
}
