package com.lala360.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthenticatedGatewayClientTest {
    @Test
    fun memoryConsentDefaultsClosedForMissingOrMalformedResponse() {
        assertFalse(parseServerMemoryConsent(JSONObject()))
        assertFalse(parseServerMemoryConsent(JSONObject("""{"enabled":true}""")))
        assertFalse(parseServerMemoryConsent(JSONObject("""{"data":{"enabled":"true"}}""")))
    }

    @Test
    fun readsOnlyServerWrappedConsentBoolean() {
        assertTrue(parseServerMemoryConsent(JSONObject("""{"data":{"enabled":true},"request_id":"r1"}""")))
        assertFalse(parseServerMemoryConsent(JSONObject("""{"data":{"enabled":false},"request_id":"r2"}""")))
    }

    @Test
    fun accessTokenRefreshUsesOneMinuteSafetyWindow() {
        assertTrue(shouldRefreshAccessToken(1000, 940))
        assertTrue(shouldRefreshAccessToken(1000, 1000))
        assertFalse(shouldRefreshAccessToken(1001, 900))
    }

    @Test
    fun authenticatedChatNeverSerializesRawLocalMemoryNotes() {
        val history = listOf(
            ChatMessage("Kullanıcı mesajı", true, MEMORY_SOURCE_NONE),
            ChatMessage("Hafıza notundan gelen özel cevap", false, MEMORY_SOURCE_MODEL),
            ChatMessage("Genel cevap", false, MEMORY_SOURCE_NONE)
        )
        val body = buildAuthenticatedChatRequestBody(
            "Yeni soru",
            history,
            memoryPermission = false
        )
        assertEquals("Yeni soru", body.getString("message"))
        assertFalse(body.getBoolean("memory_permission"))
        assertEquals(2, body.getJSONArray("history").length())
        val serialized = body.toString()
        assertFalse(serialized.contains("Hafıza notundan gelen özel cevap"))
        assertFalse(serialized.contains("memories"))
        assertFalse(serialized.contains("memory_ids"))
    }

    @Test
    fun authenticatedChatPayloadStaysBelowWorkerByteLimitForUnicodeHistory() {
        val history = (1..12).map { index ->
            ChatMessage("Özel içerik 🔐 ".repeat(350) + index, index % 2 == 0, MEMORY_SOURCE_NONE)
        }
        val body = buildAuthenticatedChatRequestBody("Yeni soru", history, memoryPermission = true)
        assertTrue(body.toString().toByteArray(Charsets.UTF_8).size <= MAX_AUTHENTICATED_CHAT_BYTES)
        assertTrue(body.getJSONArray("history").length() < 12)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMessageThatCannotFitWorkerRequestLimit() {
        buildAuthenticatedChatRequestBody("😀".repeat(8000), emptyList(), memoryPermission = false)
    }

    @Test
    fun explicitConsentAllowsOnlyCleanedHistoryAndNoRawMemoryPayload() {
        val history = listOf(
            ChatMessage("Soru", true, MEMORY_SOURCE_NONE),
            ChatMessage("Önceki hafıza yanıtı", false, MEMORY_SOURCE_MODEL)
        )
        val body = buildAuthenticatedChatRequestBody("Devam", history, memoryPermission = true)
        assertTrue(body.getBoolean("memory_permission"))
        assertEquals(2, body.getJSONArray("history").length())
        assertFalse(body.toString().contains("memories"))
    }
    @Test
    fun remoteMemoryContentPreservesTitleAndDetailAsReadableText() {
        assertEquals("Tercih\nŞekersiz Türk kahvesi", buildRemoteMemoryContent("Tercih", "Şekersiz Türk kahvesi"))
        assertEquals("Yalnız başlık", buildRemoteMemoryContent(" Yalnız başlık ", " "))
        assertTrue(buildRemoteMemoryContent("Başlık", "Detay").length <= 5000)
    }

    @Test
    fun memoryMutationRequiresExactAccountOwner() {
        assertTrue(matchesExpectedSessionOwner(null, "account-a"))
        assertTrue(matchesExpectedSessionOwner("account-a", "account-a"))
        assertFalse(matchesExpectedSessionOwner("account-a", "account-b"))
    }

}
