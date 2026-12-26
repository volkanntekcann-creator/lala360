package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthenticatedChatRequestTest {
    @Test
    fun optOutKeepsOnlyCleanHistoryAndSendsNoLocalMemoryPayload() {
        val history = listOf(
            ChatMessage("Kullanıcı mesajı", true, MEMORY_SOURCE_NONE),
            ChatMessage("Hafızadan türetilmiş yanıt", false, MEMORY_SOURCE_MODEL),
            ChatMessage("Temiz yanıt", false, MEMORY_SOURCE_NONE)
        )

        val body = buildV1ChatRequestBody(" Yeni mesaj ", history, false)

        assertEquals("Yeni mesaj", body.getString("message"))
        assertFalse(body.getBoolean("memory_permission"))
        assertEquals(2, body.getJSONArray("history").length())
        assertEquals("user", body.getJSONArray("history").getJSONObject(0).getString("role"))
        assertEquals("assistant", body.getJSONArray("history").getJSONObject(1).getString("role"))
        assertEquals("Temiz yanıt", body.getJSONArray("history").getJSONObject(1).getString("content"))
        assertFalse(body.has("memories"))
        assertFalse(body.has("memory_ids"))
    }

    @Test
    fun optInSendsOnlyFilteredHistoryAndNeverLocalNoteContents() {
        val history = listOf(
            ChatMessage("Önceki soru", true, MEMORY_SOURCE_NONE),
            ChatMessage("Önceki yanıt", false, MEMORY_SOURCE_NONE)
        )

        val body = buildV1ChatRequestBody("Yeni soru", history, true)
        val sent = body.getJSONArray("history")

        assertTrue(body.getBoolean("memory_permission"))
        assertEquals(2, sent.length())
        assertEquals("user", sent.getJSONObject(0).getString("role"))
        assertEquals("assistant", sent.getJSONObject(1).getString("role"))
        assertFalse(body.has("memories"))
        assertFalse(body.has("memory_ids"))
    }
}
