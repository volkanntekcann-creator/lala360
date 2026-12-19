package com.lala360.app

import java.util.Base64

internal data class PendingMemory(
    val id: String,
    val title: String,
    val detail: String,
    val queuedAtEpochMs: Long
)

/**
 * Durable local outbox codec and bounded queue operations.
 * A record remains pending until an explicit server acknowledgement.
 */
internal data class MemoryDraftSaveResult(
    val title: String,
    val detail: String,
    val showError: Boolean
)

internal fun applyMemoryDraftSaveResult(title: String, detail: String, saved: Boolean): MemoryDraftSaveResult =
    if (saved) MemoryDraftSaveResult("", "", false)
    else MemoryDraftSaveResult(title, detail, true)

internal object MemoryOutbox {
    const val MAX_PENDING_RECORDS = 500
    private const val FORMAT_HEADER = "LALA_OUTBOX_V1"

    fun enqueue(
        current: List<PendingMemory>,
        item: PendingMemory
    ): List<PendingMemory> {
        if (current.any { it.id == item.id }) return current
        if (current.size >= MAX_PENDING_RECORDS) return current
        return current + item
    }

    fun acknowledge(current: List<PendingMemory>, acknowledgedId: String): List<PendingMemory> =
        current.filterNot { it.id == acknowledgedId }

    fun serialize(items: List<PendingMemory>): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        fun field(value: String) = encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
        return buildString {
            append(FORMAT_HEADER).append('\n')
            items.take(MAX_PENDING_RECORDS).forEach { item ->
                append(field(item.id)).append('|')
                    .append(field(item.title)).append('|')
                    .append(field(item.detail)).append('|')
                    .append(item.queuedAtEpochMs).append('\n')
            }
        }
    }

    /** Malformed rows are isolated; valid rows survive partial queue corruption. */
    fun deserialize(raw: String): List<PendingMemory> {
        if (raw.isBlank()) return emptyList()
        val lines = raw.lineSequence().toList()
        if (lines.firstOrNull() != FORMAT_HEADER) return emptyList()
        val decoder = Base64.getUrlDecoder()
        fun field(value: String) = String(decoder.decode(value), Charsets.UTF_8)
        val restored = mutableListOf<PendingMemory>()
        for (line in lines.drop(1)) {
            if (line.isBlank() || restored.size >= MAX_PENDING_RECORDS) continue
            try {
                val parts = line.split('|')
                if (parts.size != 4) continue
                val id = field(parts[0])
                val title = field(parts[1])
                val detail = field(parts[2])
                val timestamp = parts[3].toLong()
                if (id.isBlank() || timestamp < 0 || restored.any { it.id == id }) continue
                restored += PendingMemory(id, title, detail, timestamp)
            } catch (_: Exception) {
                // Skip this row only; continue restoring subsequent valid rows.
            }
        }
        return restored
    }
}
