package com.lala360.app

internal data class MemoryItem(
    val id: String,
    val title: String,
    val detail: String
)

internal data class PendingMemory(
    val id: String,
    val title: String,
    val detail: String,
    val queuedAtEpochMs: Long
)

/**
 * Pure local outbox operations. A record remains pending until an explicit
 * server acknowledgement is received by a future sync implementation.
 */
internal object MemoryOutbox {
    fun enqueue(
        current: List<PendingMemory>,
        item: MemoryItem,
        queuedAtEpochMs: Long
    ): List<PendingMemory> {
        if (current.any { it.id == item.id }) return current
        return current + PendingMemory(
            id = item.id,
            title = item.title,
            detail = item.detail,
            queuedAtEpochMs = queuedAtEpochMs
        )
    }

    fun acknowledge(
        current: List<PendingMemory>,
        acknowledgedId: String
    ): List<PendingMemory> = current.filterNot { it.id == acknowledgedId }
}
