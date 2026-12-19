package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenVaultTest {
    @Test
    fun migratesLegacyPlaintextAndRemovesItAfterEncryptedWrite() {
        val store = FakeTokenStore(legacy = "old-secret")
        val vault = TokenVault(store, PrefixCipher())

        assertEquals("old-secret", vault.load())
        assertEquals("enc:old-secret", store.encrypted)
        assertNull(store.legacy)
    }

    @Test
    fun readsEncryptedTokenWithoutUsingLegacyValue() {
        val store = FakeTokenStore(encrypted = "enc:current-secret", legacy = "stale-plaintext")
        val vault = TokenVault(store, PrefixCipher())

        assertEquals("current-secret", vault.load())
        assertEquals("stale-plaintext", store.legacy)
    }

    @Test
    fun failedMigrationKeepsLegacyToken() {
        val store = FakeTokenStore(legacy = "old-secret", allowWrite = false)
        val vault = TokenVault(store, PrefixCipher())

        assertThrows(IllegalStateException::class.java) { vault.load() }
        assertEquals("old-secret", store.legacy)
        assertNull(store.encrypted)
    }

    @Test
    fun saveReplacesLegacyTokenOnlyAfterEncryptionAndCommit() {
        val store = FakeTokenStore(legacy = "old-secret")
        val vault = TokenVault(store, PrefixCipher())

        assertTrue(vault.save("new-secret"))
        assertEquals("enc:new-secret", store.encrypted)
        assertNull(store.legacy)
    }

    @Test
    fun failedSaveDoesNotChangeExistingToken() {
        val store = FakeTokenStore(legacy = "old-secret", allowWrite = false)
        val vault = TokenVault(store, PrefixCipher())

        assertFalse(vault.save("new-secret"))
        assertEquals("old-secret", store.legacy)
        assertNull(store.encrypted)
    }

    @Test
    fun encryptedTokenFailureDoesNotFallBackToPlaintext() {
        val store = FakeTokenStore(encrypted = "invalid-envelope", legacy = "stale-plaintext")
        val vault = TokenVault(store, PrefixCipher())

        assertThrows(IllegalArgumentException::class.java) { vault.load() }
        assertEquals("stale-plaintext", store.legacy)
    }

    private class FakeTokenStore(
        var encrypted: String? = null,
        var legacy: String? = null,
        var allowWrite: Boolean = true
    ) : TokenVaultStore {
        override fun encryptedToken(): String? = encrypted
        override fun legacyToken(): String? = legacy

        override fun replaceLegacyWithEncrypted(envelope: String): Boolean {
            if (!allowWrite) return false
            encrypted = envelope
            legacy = null
            return true
        }
    }

    private class PrefixCipher : TokenCipher {
        override fun encrypt(plainText: String): String = "enc:$plainText"

        override fun decrypt(envelope: String): String {
            require(envelope.startsWith("enc:")) { "invalid envelope" }
            return envelope.removePrefix("enc:")
        }
    }
}
