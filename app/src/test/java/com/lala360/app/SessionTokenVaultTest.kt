package com.lala360.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionTokenVaultTest {
    @Test
    fun unwrapsWorkerDataEnvelopeForGoogleChallengeAndSessionPayloads() {
        val challenge = unwrapGatewayResponse(
            JSONObject("""{"data":{"challenge_id":"challenge-1","nonce":"nonce-1"},"request_id":"request-1"}""")
        )
        assertEquals("challenge-1", challenge.getString("challenge_id"))
        assertEquals("nonce-1", challenge.getString("nonce"))

        val session = unwrapGatewayResponse(
            JSONObject("""{"data":{"access_token":"access","refresh_token":"refresh","user_id":"user-1","expires_in":600,"refresh_expires_in":2592000},"request_id":"request-2"}""")
        )
        assertEquals("access", session.getString("access_token"))
        assertEquals("refresh", session.getString("refresh_token"))
        assertEquals("user-1", session.getString("user_id"))
    }

    @Test
    fun keepsDirectAuthPayloadsCompatible() {
        val direct = JSONObject("""{"ok":true}""")
        assertEquals(direct.toString(), unwrapGatewayResponse(direct).toString())
    }

    private class FakeCipher : TokenCipher {
        override fun encrypt(plainText: String): String = "encrypted:$plainText"
        override fun decrypt(envelope: String): String {
            require(envelope.startsWith("encrypted:"))
            return envelope.removePrefix("encrypted:")
        }
    }

    private class FakeStore : SessionTokenStore {
        var value: String? = null
        var writeResult = true
        override fun read(): String? = value
        override fun write(value: String): Boolean {
            if (writeResult) this.value = value
            return writeResult
        }
        override fun clear(): Boolean {
            value = null
            return true
        }
    }

    private fun session() = LalaSession(
        accessToken = "access-token",
        refreshToken = "refresh-token",
        userId = "google:user-hash",
        accessExpiresAtEpochSeconds = 1_800_000_000,
        refreshExpiresAtEpochSeconds = 1_802_000_000
    )

    @Test
    fun savesAndLoadsEncryptedSession() {
        val store = FakeStore()
        val vault = SessionTokenVault(store, FakeCipher())
        assertTrue(vault.save(session()))
        assertTrue(store.value!!.startsWith("encrypted:"))
        assertEquals(session(), vault.load())
    }

    @Test
    fun returnsNullWhenNoSessionExists() {
        assertNull(SessionTokenVault(FakeStore(), FakeCipher()).load())
    }

    @Test
    fun clearRemovesOnlyStoredSession() {
        val store = FakeStore()
        val vault = SessionTokenVault(store, FakeCipher())
        vault.save(session())
        assertTrue(vault.clear())
        assertNull(vault.load())
    }

    @Test
    fun reportsStoreWriteFailure() {
        val store = FakeStore().apply { writeResult = false }
        val vault = SessionTokenVault(store, FakeCipher())
        assertFalse(vault.save(session()))
        assertNull(vault.load())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankRefreshToken() {
        SessionTokenVault(FakeStore(), FakeCipher()).save(session().copy(refreshToken = " "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidSessionExpiryOrder() {
        SessionTokenVault(FakeStore(), FakeCipher()).save(
            session().copy(refreshExpiresAtEpochSeconds = 1_799_999_999)
        )
    }
}
