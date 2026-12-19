package com.lala360.app

import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class SessionTokenVaultTest {
    private class FakeStore : SessionTokenStore {
        var value: String? = null
        var allowWrite = true
        override fun read() = value
        override fun write(value: String): Boolean {
            if (!allowWrite) return false
            this.value = value
            return true
        }
        override fun clear(): Boolean { value = null; return true }
    }

    private class FakeCipher : TokenCipher {
        override fun encrypt(plainText: String) = "encrypted:" + Base64.getEncoder().encodeToString(plainText.toByteArray(Charsets.UTF_8))
        override fun decrypt(envelope: String): String {
            require(envelope.startsWith("encrypted:"))
            return String(Base64.getDecoder().decode(envelope.removePrefix("encrypted:")), Charsets.UTF_8)
        }
    }

    @Test fun sessionRoundTripsWithoutPlaintextStorage() {
        val store = FakeStore()
        val vault = SessionTokenVault(store, FakeCipher())
        val session = LalaSession("access-secret", "refresh-secret", "google:123", 1000, 2000)
        assertTrue(vault.save(session))
        assertFalse(store.value!!.contains("access-secret"))
        assertFalse(store.value!!.contains("refresh-secret"))
        assertEquals(session, vault.load())
    }

    @Test fun failedWriteDoesNotReplaceExistingSession() {
        val store = FakeStore()
        val vault = SessionTokenVault(store, FakeCipher())
        val old = LalaSession("old-access", "old-refresh", "google:old", 100, 200)
        assertTrue(vault.save(old))
        val before = store.value
        store.allowWrite = false
        assertFalse(vault.save(LalaSession("new-access", "new-refresh", "google:new", 300, 400)))
        assertEquals(before, store.value)
        assertEquals(old, vault.load())
    }

    @Test fun clearRemovesStoredSession() {
        val store = FakeStore()
        val vault = SessionTokenVault(store, FakeCipher())
        assertTrue(vault.save(LalaSession("a", "r", "google:1", 10, 20)))
        assertTrue(vault.clear())
        assertNull(vault.load())
    }
}
