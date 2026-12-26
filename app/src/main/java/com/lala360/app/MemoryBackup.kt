package com.lala360.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class MemoryBackupData(
    val memories: List<MemoryItem>,
    val pendingOutbox: List<PendingMemory>
)

internal data class MemoryBackupMergeResult(
    val memories: List<MemoryItem>,
    val pendingOutbox: List<PendingMemory>,
    val memoriesAdded: Int,
    val memoriesSkippedAsDuplicates: Int,
    val conflictingMemoryIds: List<String>,
    val pendingAdded: Int,
    val pendingSkipped: Int,
    val pendingOverflow: Int
)

internal object MemoryBackup {
    const val FORMAT = "lala360-memory-backup"
    const val SCHEMA_VERSION = 1
    const val MAX_FILE_BYTES = 5 * 1024 * 1024
    const val MAX_MEMORY_RECORDS = 10_000
    private const val MAX_FIELD_CHARS = 10_000

    fun encode(memories: List<MemoryItem>, pending: List<PendingMemory>, exportedAtEpochMs: Long = System.currentTimeMillis()): String {
        require(memories.size <= MAX_MEMORY_RECORDS) { "Yedekte en fazla 10.000 hafıza kaydı bulunabilir." }
        val memoryArray = JSONArray()
        memories.forEach { item ->
            memoryArray.put(JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("detail", item.detail))
        }
        val pendingArray = JSONArray()
        pending.take(MemoryOutbox.MAX_PENDING_RECORDS).forEach { item ->
            pendingArray.put(JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("detail", item.detail)
                .put("queuedAtEpochMs", item.queuedAtEpochMs)
                .put("operation", item.operation.name))
        }
        val encoded = JSONObject()
            .put("format", FORMAT)
            .put("schemaVersion", SCHEMA_VERSION)
            .put("exportedAtEpochMs", exportedAtEpochMs)
            .put("memories", memoryArray)
            .put("pendingOutbox", pendingArray)
            .toString(2)
        require(encoded.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) {
            "Yedek 5 MB sınırını aşıyor; hafızayı daha küçük gruplara bölmek gerekiyor."
        }
        return encoded
    }

    fun decode(raw: String): MemoryBackupData {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) { "Yedek dosyası 5 MB sınırını aşıyor." }
        val root = JSONObject(raw)
        require(root.optString("format") == FORMAT) { "Bu dosya Lala360 hafıza yedeği değil." }
        require(root.optInt("schemaVersion", -1) == SCHEMA_VERSION) { "Desteklenmeyen yedek biçimi sürümü." }
        require(root.has("exportedAtEpochMs") && root.getLong("exportedAtEpochMs") >= 0) { "Yedek tarihi geçersiz." }
        val memoryArray = root.getJSONArray("memories")
        val pendingArray = root.getJSONArray("pendingOutbox")
        require(memoryArray.length() <= MAX_MEMORY_RECORDS) { "Yedekte izin verilenden fazla hafıza kaydı var." }
        require(pendingArray.length() <= MemoryOutbox.MAX_PENDING_RECORDS) { "Bekleyen kayıt sayısı sınırı aşıyor." }

        val memories = mutableListOf<MemoryItem>()
        val memoryIds = mutableSetOf<String>()
        for (index in 0 until memoryArray.length()) {
            val item = memoryArray.getJSONObject(index)
            val id = validUuid(item.getString("id"))
            val title = validField(item.getString("title"), "Başlık")
            val detail = validField(item.getString("detail"), "Ayrıntı")
            require(memoryIds.add(id)) { "Yedekte yinelenen hafıza kimliği var: $id" }
            memories += MemoryItem(title, detail, id)
        }

        val pending = mutableListOf<PendingMemory>()
        val pendingIds = mutableSetOf<String>()
        val memoriesById = memories.associateBy { it.id }
        for (index in 0 until pendingArray.length()) {
            val item = pendingArray.getJSONObject(index)
            val id = validUuid(item.getString("id"))
            val operation = try {
                MemoryOperation.valueOf(item.optString("operation", MemoryOperation.UPSERT.name))
            } catch (_: Exception) {
                throw IllegalArgumentException("Yedekteki bekleyen işlem türü geçersiz.")
            }
            val title = if (operation == MemoryOperation.DELETE) item.optString("title", "") else validField(item.getString("title"), "Bekleyen kayıt başlığı")
            val detail = if (operation == MemoryOperation.DELETE) item.optString("detail", "") else validField(item.getString("detail"), "Bekleyen kayıt ayrıntısı")
            val queuedAt = item.getLong("queuedAtEpochMs")
            require(queuedAt >= 0) { "Bekleyen kayıt tarihi geçersiz." }
            require(pendingIds.add(id)) { "Yedekte yinelenen bekleyen kayıt kimliği var: $id" }
            if (operation == MemoryOperation.DELETE) {
                require(title.isEmpty() && detail.isEmpty()) { "Silme tombstone kaydı içerik taşıyamaz." }
            } else {
                val memory = memoriesById[id]
                require(memory != null && memory.title == title && memory.detail == detail) {
                    "Bekleyen kayıt, yedekteki hafıza notuyla eşleşmiyor: $id"
                }
            }
            pending += PendingMemory(id, title, detail, queuedAt, operation)
        }
        return MemoryBackupData(memories, pending)
    }

    fun merge(
        localMemories: List<MemoryItem>,
        localPending: List<PendingMemory>,
        incoming: MemoryBackupData
    ): MemoryBackupMergeResult {
        val localById = localMemories.associateBy { it.id }
        val additions = mutableListOf<MemoryItem>()
        val conflicts = mutableListOf<String>()
        var duplicates = 0

        incoming.memories.forEach { item ->
            val existing = localById[item.id]
            when {
                existing == null -> additions += item
                existing.title == item.title && existing.detail == item.detail -> duplicates++
                else -> conflicts += item.id
            }
        }

        val incomingDeleteIds = incoming.pendingOutbox
            .filter { it.operation == MemoryOperation.DELETE }
            .map { it.id }
            .toSet()
        val mergedMemories = (localMemories + additions).filterNot { it.id in incomingDeleteIds }
        require(mergedMemories.size <= MAX_MEMORY_RECORDS) {
            "Geri yükleme 10.000 hafıza kaydı sınırını aşacağı için uygulanmadı."
        }
        val mergedById = mergedMemories.associateBy { it.id }
        val mergedPending = localPending.toMutableList()
        var pendingAdded = 0
        var pendingSkipped = 0
        var pendingOverflow = 0

        incoming.pendingOutbox.forEach { item ->
            val existingIndex = mergedPending.indexOfFirst { it.id == item.id }
            val memory = mergedById[item.id]
            when {
                item.operation == MemoryOperation.DELETE && existingIndex >= 0 &&
                    mergedPending[existingIndex].operation == MemoryOperation.DELETE -> pendingSkipped++
                item.operation == MemoryOperation.DELETE && existingIndex >= 0 -> {
                    mergedPending[existingIndex] = item
                    pendingAdded++
                }
                item.operation == MemoryOperation.UPSERT && existingIndex >= 0 -> pendingSkipped++
                item.operation == MemoryOperation.UPSERT &&
                    (item.id in conflicts || memory == null ||
                        memory.title != item.title || memory.detail != item.detail) -> pendingSkipped++
                mergedPending.size >= MemoryOutbox.MAX_PENDING_RECORDS -> pendingOverflow++
                else -> {
                    mergedPending += item
                    pendingAdded++
                }
            }
        }

        return MemoryBackupMergeResult(
            memories = mergedMemories,
            pendingOutbox = mergedPending,
            memoriesAdded = additions.size,
            memoriesSkippedAsDuplicates = duplicates,
            conflictingMemoryIds = conflicts,
            pendingAdded = pendingAdded,
            pendingSkipped = pendingSkipped,
            pendingOverflow = pendingOverflow
        )
    }

    private fun validUuid(value: String): String {
        val parsed = UUID.fromString(value)
        val canonical = parsed.toString()
        require(canonical.equals(value, ignoreCase = true)) { "Geçersiz hafıza kimliği: $value" }
        return canonical
    }

    private fun validField(value: String, label: String): String {
        require(value.isNotBlank()) { "$label boş olamaz." }
        require(value.length <= MAX_FIELD_CHARS) { "$label çok uzun." }
        return value
    }
}
