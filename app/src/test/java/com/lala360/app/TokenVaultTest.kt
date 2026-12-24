package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenVaultTest {
    @Test fun migratesLegacyTokenOnlyAfterEncryptedValueIsWrittenAndVerified() {
        val store = FakeTokenStore(legacy = "old-secret")
        assertEquals("old-secret", TokenVault(store, PrefixCipher()).load())
        assertEquals("enc:old-secret", store.encrypted)
        assertNull(store.legacy)
    }

    @Test fun failedEncryptedWritePreservesLegacyToken() {
        val store = FakeTokenStore(legacy = "old-secret", allowEncryptedWrite = false)
        assertThrows(IllegalStateException::class.java) { TokenVault(store, PrefixCipher()).load() }
        assertEquals("old-secret", store.legacy)
        assertNull(store.encrypted)
    }

    @Test fun failedLegacyCleanupKeepsEncryptedAndOriginalToken() {
        val store = FakeTokenStore(legacy = "old-secret", allowLegacyRemoval = false)
        assertThrows(IllegalStateException::class.java) { TokenVault(store, PrefixCipher()).load() }
        assertEquals("old-secret", store.legacy)
        assertEquals("enc:old-secret", store.encrypted)
    }

    @Test fun readsEncryptedTokenWithoutTouchingLegacyValue() {
        val store = FakeTokenStore(encrypted = "enc:current-secret", legacy = "old-secret")
        assertEquals("current-secret", TokenVault(store, PrefixCipher()).load())
        assertEquals("old-secret", store.legacy)
    }

    @Test fun invalidEncryptedTokenDoesNotFallBackToPlaintextOrDeleteIt() {
        val store = FakeTokenStore(encrypted = "invalid-envelope", legacy = "old-secret")
        assertThrows(IllegalArgumentException::class.java) { TokenVault(store, PrefixCipher()).load() }
        assertEquals("old-secret", store.legacy)
    }

    @Test fun saveWritesEncryptedTokenAndThenRemovesLegacyValue() {
        val store = FakeTokenStore(legacy = "old-secret")
        assertTrue(TokenVault(store, PrefixCipher()).save("new-secret"))
        assertEquals("enc:new-secret", store.encrypted)
        assertNull(store.legacy)
    }

    @Test fun failedSaveWritePreservesExistingLegacyToken() {
        val store = FakeTokenStore(legacy = "old-secret", allowEncryptedWrite = false)
        assertFalse(TokenVault(store, PrefixCipher()).save("new-secret"))
        assertEquals("old-secret", store.legacy)
        assertNull(store.encrypted)
    }

    @Test fun failedSaveCleanupReportsFailureAndRetainsLegacyValue() {
        val store = FakeTokenStore(legacy = "old-secret", allowLegacyRemoval = false)
        assertFalse(TokenVault(store, PrefixCipher()).save("new-secret"))
        assertEquals("old-secret", store.legacy)
        assertEquals("enc:new-secret", store.encrypted)
    }

    private class FakeTokenStore(
        var encrypted: String? = null,
        var legacy: String? = null,
        var allowEncryptedWrite: Boolean = true,
        var allowLegacyRemoval: Boolean = true
    ) : TokenVaultStore {
        override fun encryptedToken(): String? = encrypted
        override fun legacyToken(): String? = legacy
        override fun writeEncrypted(envelope: String): Boolean {
            if (!allowEncryptedWrite) return false
            encrypted = envelope
            return true
        }
        override fun removeLegacy(): Boolean {
            if (!allowLegacyRemoval) return false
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
