package com.lala360.app

import org.json.JSONArray
import org.json.JSONObject

internal const val MEMORY_SOURCE_NONE = "none"
internal const val MEMORY_SOURCE_LOCAL = "local"
internal const val MEMORY_SOURCE_MODEL = "model"
internal const val MEMORY_SOURCE_UNKNOWN = "unknown"

internal data class ChatMessage(
    val text: String,
    val fromUser: Boolean,
    val memorySource: String = if (fromUser) MEMORY_SOURCE_NONE else MEMORY_SOURCE_UNKNOWN
)

internal data class LalaReply(val text: String, val memorySource: String)

internal fun normalizeMemorySource(value: String?, fromUser: Boolean = false): String {
    if (fromUser) return MEMORY_SOURCE_NONE
    return when (value) {
        MEMORY_SOURCE_NONE, MEMORY_SOURCE_LOCAL, MEMORY_SOURCE_MODEL, MEMORY_SOURCE_UNKNOWN -> value.orEmpty()
        else -> MEMORY_SOURCE_UNKNOWN
    }
}

internal fun decodeChatMessage(json: JSONObject): ChatMessage {
    val fromUser = json.optBoolean("fromUser", false)
    val source = if (json.has("memorySource")) {
        normalizeMemorySource(json.optString("memorySource"), fromUser)
    } else if (fromUser) MEMORY_SOURCE_NONE else MEMORY_SOURCE_UNKNOWN
    return ChatMessage(json.optString("text"), fromUser, source)
}

internal fun encodeChatMessages(items: List<ChatMessage>): String {
    val array = JSONArray()
    items.forEach { item ->
        array.put(JSONObject()
            .put("text", item.text)
            .put("fromUser", item.fromUser)
            .put("memorySource", normalizeMemorySource(item.memorySource, item.fromUser)))
    }
    return array.toString()
}

internal fun filterHistoryForMemoryPermission(
    history: List<ChatMessage>,
    memoryTransferEnabled: Boolean
): List<ChatMessage> = if (memoryTransferEnabled) history else history.filter { message ->
    message.fromUser || message.memorySource == MEMORY_SOURCE_NONE
}


internal fun buildChatRequestBody(
    message: String,
    history: List<ChatMessage>,
    memories: List<MemoryItem>,
    memoryTransferEnabled: Boolean
): JSONObject {
    val historyJson = JSONArray()
    filterHistoryForMemoryPermission(history, memoryTransferEnabled).takeLast(12).forEach { item ->
        historyJson.put(JSONObject()
            .put("role", if (item.fromUser) "user" else "assistant")
            .put("content", item.text))
    }
    val memoriesJson = JSONArray()
    (if (memoryTransferEnabled) memories else emptyList()).take(20).forEach { item ->
        memoriesJson.put(JSONObject()
            .put("title", item.title.take(100))
            .put("detail", item.detail.take(500)))
    }
    return JSONObject()
        .put("message", message)
        .put("memory_permission", memoryTransferEnabled)
        .put("history", historyJson)
        .put("memories", memoriesJson)
}
