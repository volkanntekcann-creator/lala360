package com.lala360.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageTest {
    @Test
    fun legacyAssistantMessageHasUnknownProvenance() {
        val message = decodeChatMessage(JSONObject("""{"text":"Eski yanıt","fromUser":false}"""))
        assertEquals(MEMORY_SOURCE_UNKNOWN, message.memorySource)
    }

    @Test
    fun legacyUserMessageHasNoMemoryProvenance() {
        val message = decodeChatMessage(JSONObject("""{"text":"Eski soru","fromUser":true}"""))
        assertEquals(MEMORY_SOURCE_NONE, message.memorySource)
    }

    @Test
    fun memoryDisabledHistoryKeepsUserAndKnownCleanAssistantMessagesOnly() {
        val history = listOf(
            ChatMessage("Kullanıcı mesajı", true, MEMORY_SOURCE_NONE),
            ChatMessage("Temiz yanıt", false, MEMORY_SOURCE_NONE),
            ChatMessage("Yerel not yanıtı", false, MEMORY_SOURCE_LOCAL),
            ChatMessage("Model not yanıtı", false, MEMORY_SOURCE_MODEL),
            ChatMessage("Eski ve kaynağı bilinmeyen yanıt", false, MEMORY_SOURCE_UNKNOWN)
        )

        val filtered = filterHistoryForMemoryPermission(history, false)

        assertEquals(listOf("Kullanıcı mesajı", "Temiz yanıt"), filtered.map { it.text })
    }

    @Test
    fun memoryEnabledHistoryKeepsAllMessages() {
        val history = listOf(
            ChatMessage("Kullanıcı", true, MEMORY_SOURCE_NONE),
            ChatMessage("Hafıza kullanan yanıt", false, MEMORY_SOURCE_MODEL),
            ChatMessage("Kaynağı bilinmeyen eski yanıt", false, MEMORY_SOURCE_UNKNOWN)
        )

        assertEquals(history, filterHistoryForMemoryPermission(history, true))
    }

    @Test
    fun encodingPersistsSingleMemorySourceField() {
        val encoded = encodeChatMessages(listOf(
            ChatMessage("Ece'nin sevdiği renk mor.", false, MEMORY_SOURCE_LOCAL)
        ))
        val item = JSONObject(org.json.JSONArray(encoded).getJSONObject(0).toString())
        assertEquals(MEMORY_SOURCE_LOCAL, item.getString("memorySource"))
        assertFalse(item.has("memoryUsed"))
        assertTrue(item.has("text"))
        assertTrue(item.has("fromUser"))
    }

    @Test
    fun invalidAssistantProvenanceFailsClosedAsUnknown() {
        assertEquals(MEMORY_SOURCE_UNKNOWN, normalizeMemorySource("unrecognized"))
    }


    @Test
    fun disablingPermissionRemovesMemoryAnswerFromNextOutgoingRequest() {
        val history = listOf(
            ChatMessage("Ece'nin favori rengi ne?", true, MEMORY_SOURCE_NONE),
            ChatMessage("Ece'nin sevdiği renk mor.", false, MEMORY_SOURCE_MODEL),
            ChatMessage("Başka konuda da yardımcı olayım mı?", false, MEMORY_SOURCE_NONE)
        )
        val body = buildChatRequestBody(
            message = "Devam edelim.",
            history = history,
            memories = listOf(MemoryItem("Kurgusal tercih", "Ece'nin sevdiği renk mor.", "synthetic-ece")),
            memoryTransferEnabled = false
        )

        assertFalse(body.toString().contains("Ece'nin sevdiği renk mor."))
        assertEquals(0, body.getJSONArray("memories").length())
        assertEquals(false, body.getBoolean("memory_permission"))
        val outgoingHistory = body.getJSONArray("history")
        assertEquals(2, outgoingHistory.length())
        assertEquals("Ece'nin favori rengi ne?", outgoingHistory.getJSONObject(0).getString("content"))
        assertEquals("Başka konuda da yardımcı olayım mı?", outgoingHistory.getJSONObject(1).getString("content"))
    }


    @Test
    fun deletingMemoryScrubsMatchingUserSecretsAndMemoryDerivedAssistantReplies() {
        val history = listOf(
            ChatMessage("Geçici doğrulama kelimem KAVUN-73.", true, MEMORY_SOURCE_NONE),
            ChatMessage("Bunu bu sohbet içinde kullanabilirim.", false, MEMORY_SOURCE_NONE),
            ChatMessage("KAVUN-73", false, MEMORY_SOURCE_MODEL),
            ChatMessage("Bugün başka bir konuya geçelim.", false, MEMORY_SOURCE_NONE),
            ChatMessage("Özel ifadem SESSİZ-ORMAN-27.", true, MEMORY_SOURCE_NONE),
            ChatMessage("Anladım.", false, MEMORY_SOURCE_UNKNOWN)
        )

        val afterDelete = scrubChatHistoryForDeletedMemory(
            history,
            MemoryItem("Geçici doğrulama kelimesi", "Eski doğrulama kelimesi: KAVUN-73.")
        )

        assertEquals(
            listOf(
                "Bunu bu sohbet içinde kullanabilirim.",
                "Bugün başka bir konuya geçelim.",
                "Özel ifadem SESSİZ-ORMAN-27."
            ),
            afterDelete.map { it.text }
        )
    }

    @Test
    fun deletionScrubsDistinctiveSyntheticMarkersAcrossMutationCases() {
        val markers = listOf("KAVUN-73", "GİZLİ-ANKA-62", "MAVİ-KAPI-44", "SESSİZ-ORMAN-27")
        markers.forEach { marker ->
            val history = listOf(
                ChatMessage("Silinecek değer: $marker", true, MEMORY_SOURCE_NONE),
                ChatMessage("Güvenli, ilgisiz sohbet mesajı.", false, MEMORY_SOURCE_NONE)
            )
            val filtered = scrubChatHistoryForDeletedMemory(
                history,
                MemoryItem("Sentetik silme senaryosu", "Silinmiş değer: $marker")
            )
            assertEquals(listOf("Güvenli, ilgisiz sohbet mesajı."), filtered.map { it.text })
        }
    }

    @Test
    fun deletingMemoryRemovesExactDetailEvenWithoutDistinctiveCode() {
        val history = listOf(
            ChatMessage("Toplantı tarihi 14 Mayıs olarak kaydedilmişti.", true, MEMORY_SOURCE_NONE),
            ChatMessage("Bunun dışında takvimi de düzenleyebilirim.", false, MEMORY_SOURCE_NONE)
        )

        val afterDelete = scrubChatHistoryForDeletedMemory(
            history,
            MemoryItem("Toplantı tarihi", "Toplantı tarihi 14 Mayıs olarak kaydedilmişti.")
        )

        assertEquals(
            listOf("Bunun dışında takvimi de düzenleyebilirim."),
            afterDelete.map { it.text }
        )
    }

}
