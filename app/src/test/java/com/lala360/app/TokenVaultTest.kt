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
        assertNull(store.pending)
    }

    @Test fun migrationCleanupFailureDoesNotHideCommittedEncryptedToken() {
        val store = FakeTokenStore(legacy = "old-secret", allowLegacyRemoval = false)
        assertEquals("old-secret", TokenVault(store, PrefixCipher()).load())
        assertEquals("enc:old-secret", store.encrypted)
        assertEquals("old-secret", store.legacy)

        store.allowLegacyRemoval = true
        assertEquals("old-secret", TokenVault(store, PrefixCipher()).load())
        assertNull(store.legacy)
    }

    @Test fun failedStagingWritePreservesLegacyToken() {
        val store = FakeTokenStore(legacy = "old-secret", allowPendingWrite = false)
        assertFalse(TokenVault(store, PrefixCipher()).save("new-secret"))
        assertEquals("old-secret", store.legacy)
        assertNull(store.encrypted)
    }

    @Test fun legacyCleanupFailureDoesNotMisreportCommittedSave() {
        val store = FakeTokenStore(legacy = "old-secret", allowLegacyRemoval = false)
        assertTrue(TokenVault(store, PrefixCipher()).save("new-secret"))
        assertEquals("old-secret", store.legacy)
        assertEquals("enc:new-secret", store.encrypted)
    }

    @Test fun loadRetriesLegacyCleanupAfterCommittedEncryptedSave() {
        val store = FakeTokenStore(encrypted = "enc:new-secret", legacy = "old-secret")
        assertEquals("new-secret", TokenVault(store, PrefixCipher()).load())
        assertNull(store.legacy)
    }

    @Test fun readsEncryptedTokenAndRetriesLegacyCleanup() {
        val store = FakeTokenStore(encrypted = "enc:current-secret", legacy = "old-secret")
        assertEquals("current-secret", TokenVault(store, PrefixCipher()).load())
        assertNull(store.legacy)
    }

    @Test fun invalidEncryptedTokenDoesNotFallBackToPlaintextOrDeleteIt() {
        val store = FakeTokenStore(encrypted = "invalid-envelope", legacy = "old-secret")
        assertThrows(IllegalArgumentException::class.java) { TokenVault(store, PrefixCipher()).load() }
        assertEquals("old-secret", store.legacy)
    }

    @Test fun savePromotesVerifiedStagedTokenAndThenRemovesLegacyValue() {
        val store = FakeTokenStore(legacy = "old-secret")
        assertTrue(TokenVault(store, PrefixCipher()).save("new-secret"))
        assertEquals("enc:new-secret", store.encrypted)
        assertNull(store.legacy)
        assertNull(store.pending)
    }

    @Test fun failedPromotionPreservesPreviouslyActiveEncryptedTokenAndLegacyValue() {
        val store = FakeTokenStore(
            encrypted = "enc:previous-secret",
            legacy = "old-secret",
            allowPromotion = false
        )
        assertFalse(TokenVault(store, PrefixCipher()).save("new-secret"))
        assertEquals("enc:previous-secret", store.encrypted)
        assertEquals("old-secret", store.legacy)
        assertNull(store.pending)
    }

    @Test fun failedPendingVerificationDoesNotReplacePreviouslyActiveToken() {
        val store = FakeTokenStore(
            encrypted = "enc:previous-secret",
            pendingReadOverride = "corrupt"
        )
        assertFalse(TokenVault(store, PrefixCipher()).save("new-secret"))
        assertEquals("enc:previous-secret", store.encrypted)
        assertNull(store.pending)
    }

    @Test fun saveCleanupFailureRetainsLegacyForRetryButKeepsCommittedToken() {
        val store = FakeTokenStore(legacy = "old-secret", allowLegacyRemoval = false)
        assertTrue(TokenVault(store, PrefixCipher()).save("new-secret"))
        assertEquals("old-secret", store.legacy)
        assertEquals("enc:new-secret", store.encrypted)
    }

    private class FakeTokenStore(
        var encrypted: String? = null,
        var legacy: String? = null,
        var pending: String? = null,
        var allowPendingWrite: Boolean = true,
        var allowPromotion: Boolean = true,
        var allowLegacyRemoval: Boolean = true,
        var pendingReadOverride: String? = null
    ) : TokenVaultStore {
        override fun encryptedToken(): String? = encrypted
        override fun pendingEncryptedToken(): String? = pendingReadOverride ?: pending
        override fun legacyToken(): String? = legacy
        override fun writePendingEncrypted(envelope: String): Boolean {
            if (!allowPendingWrite) return false
            pending = envelope
            return true
        }
        override fun promotePendingEncrypted(): Boolean {
            if (!allowPromotion) return false
            encrypted = pending ?: return false
            pending = null
            return true
        }
        override fun discardPendingEncrypted(): Boolean {
            pending = null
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
