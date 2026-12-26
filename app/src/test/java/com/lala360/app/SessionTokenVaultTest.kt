package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionTokenVaultTest {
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
        var clearResult = true

        override fun read(): String? = value
        override fun write(value: String): Boolean {
            if (writeResult) this.value = value
            return writeResult
        }
        override fun clear(): Boolean {
            if (clearResult) value = null
            return clearResult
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
        val vault = SessionTokenVault(FakeStore(), FakeCipher())
        assertNull(vault.load())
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
        assertNull(store.value)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBlankRefreshToken() {
        SessionTokenVault(FakeStore(), FakeCipher()).save(session().copy(refreshToken = " "))
    }
}
