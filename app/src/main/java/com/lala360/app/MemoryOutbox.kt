package com.lala360.app

import java.util.Base64

internal enum class MemoryOperation { UPSERT, DELETE }

internal data class PendingMemory(
    val id: String,
    val title: String,
    val detail: String,
    val queuedAtEpochMs: Long,
    val operation: MemoryOperation = MemoryOperation.UPSERT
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
    private const val LEGACY_FORMAT_HEADER = "LALA_OUTBOX_V1"
    private const val FORMAT_HEADER = "LALA_OUTBOX_V2"

    /** A newer operation for the same UUID supersedes its older queued operation. */
    fun enqueue(current: List<PendingMemory>, item: PendingMemory): List<PendingMemory> {
        val existingIndex = current.indexOfFirst { it.id == item.id }
        if (existingIndex >= 0) {
            val existing = current[existingIndex]
            if (existing.operation == MemoryOperation.DELETE || item.operation == existing.operation) return current
            return current.toMutableList().also { it[existingIndex] = item }
        }
        if (current.size >= MAX_PENDING_RECORDS) return current
        return current + item
    }

    /** Acknowledge only the exact operation snapshot that the server accepted. */
    fun acknowledge(current: List<PendingMemory>, acknowledged: PendingMemory): List<PendingMemory> =
        current.filterNot { it == acknowledged }

    fun serialize(items: List<PendingMemory>): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        fun field(value: String) = encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
        return buildString {
            append(FORMAT_HEADER).append('\n')
            items.take(MAX_PENDING_RECORDS).forEach { item ->
                append(field(item.id)).append('|')
                    .append(field(item.title)).append('|')
                    .append(field(item.detail)).append('|')
                    .append(item.queuedAtEpochMs).append('|')
                    .append(item.operation.name).append('\n')
            }
        }
    }

    /** V1 rows are restored as UPSERT; malformed rows are isolated individually. */
    fun deserialize(raw: String): List<PendingMemory> {
        if (raw.isBlank()) return emptyList()
        val lines = raw.lineSequence().toList()
        val header = lines.firstOrNull()
        if (header != LEGACY_FORMAT_HEADER && header != FORMAT_HEADER) return emptyList()
        val legacy = header == LEGACY_FORMAT_HEADER
        val decoder = Base64.getUrlDecoder()
        fun field(value: String) = String(decoder.decode(value), Charsets.UTF_8)
        val restored = mutableListOf<PendingMemory>()
        for (line in lines.drop(1)) {
            if (line.isBlank() || restored.size >= MAX_PENDING_RECORDS) continue
            try {
                val parts = line.split('|')
                if (parts.size != if (legacy) 4 else 5) continue
                val id = field(parts[0])
                val title = field(parts[1])
                val detail = field(parts[2])
                val timestamp = parts[3].toLong()
                val operation = if (legacy) MemoryOperation.UPSERT else MemoryOperation.valueOf(parts[4])
                if (id.isBlank() || timestamp < 0 || restored.any { it.id == id }) continue
                if (operation == MemoryOperation.DELETE && (title.isNotEmpty() || detail.isNotEmpty())) continue
                restored += PendingMemory(id, title, detail, timestamp, operation)
            } catch (_: Exception) {
                // Skip this row only; continue restoring subsequent valid rows.
            }
        }
        return restored
    }
}
