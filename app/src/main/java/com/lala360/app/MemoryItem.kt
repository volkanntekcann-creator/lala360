package com.lala360.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class MemoryItem(
    val title: String,
    val detail: String,
    val id: String = UUID.randomUUID().toString(),
    /** Account that owns this cloud-synced note; blank for legacy/device-only notes. */
    val ownerUserId: String = ""
)

internal data class MemoryDecodeResult(
    val items: List<MemoryItem>,
    val requiresRewrite: Boolean,
    val isValid: Boolean
)

/**
 * Reads both the original title/detail-only format and the new ID-bearing format.
 * Invalid stored JSON is left untouched so a failed parse cannot erase user data.
 */
internal fun decodeMemories(serialized: String?): MemoryDecodeResult {
    val source = serialized?.takeIf { it.isNotBlank() } ?: "[]"
    return try {
        val array = JSONArray(source)
        var requiresRewrite = false
        val items = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val storedId = item.optString("id").trim()
            val id = storedId.ifBlank {
                requiresRewrite = true
                UUID.randomUUID().toString()
            }
            MemoryItem(
                title = item.optString("title"),
                detail = item.optString("detail"),
                id = id,
                ownerUserId = item.opt("ownerUserId")?.takeUnless { it == JSONObject.NULL }?.toString()?.trim().orEmpty()
            )
        }
        MemoryDecodeResult(items, requiresRewrite, true)
    } catch (_: Exception) {
        MemoryDecodeResult(emptyList(), false, false)
    }
}

internal fun encodeMemories(items: List<MemoryItem>): String {
    val array = JSONArray()
    items.forEach { item ->
        array.put(
            JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("detail", item.detail)
                .put("ownerUserId", item.ownerUserId)
        )
    }
    return array.toString()
}
