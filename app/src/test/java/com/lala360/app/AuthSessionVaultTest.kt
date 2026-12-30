package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthSessionVaultTest {
    @Test fun encryptsAndRestoresSessionWithoutStoringPlainTokens() {
        val store = FakeStore()
        val vault = AuthSessionVault(store, PrefixCipher())
        val session = AuthSession("access-value", "refresh-value", 123456789L, "google:user")

        assertTrue(vault.save(session))
        assertTrue(store.value!!.startsWith("encrypted:"))
        assertFalse(store.value!!.contains("access-value"))
        assertFalse(store.value!!.contains("refresh-value"))
        assertEquals(session, vault.load())
    }

    @Test fun clearRemovesSessionButRetainsDeviceAccountBinding() {
        val store = FakeStore("encrypted:existing", boundUserId = "google:user-a")
        val vault = AuthSessionVault(store, PrefixCipher())
        assertTrue(vault.clear())
        assertNull(vault.load())
        assertNull(store.value)
        assertEquals("google:user-a", store.boundUserId)
    }

    @Test fun rejectsIncompleteSessionWithoutOverwritingExistingValue() {
        val store = FakeStore("encrypted:existing")
        val vault = AuthSessionVault(store, PrefixCipher())
        assertFalse(vault.save(AuthSession("", "refresh", 100L, "user")))
        assertEquals("encrypted:existing", store.value)
    }

    @Test fun invalidCiphertextDoesNotReturnAPlaintextSession() {
        val store = FakeStore("corrupt")
        assertNull(AuthSessionVault(store, PrefixCipher()).load())
        assertEquals("corrupt", store.value)
    }

    @Test fun accountBindingAllowsFirstAccountAndSameAccountOnly() {
        assertTrue(isAccountBoundToSession(null, "google:user-a"))
        assertTrue(isAccountBoundToSession("google:user-a", "google:user-a"))
        assertFalse(isAccountBoundToSession("google:user-a", "google:user-b"))
        assertFalse(isAccountBoundToSession("google:user-a", ""))
    }

    private class FakeStore(
        var value: String? = null,
        val boundUserId: String? = null
    ) : AuthSessionStore {
        override fun readEncryptedSession(): String? = value
        override fun writeEncryptedSession(value: String): Boolean {
            this.value = value
            return true
        }
        override fun clearEncryptedSession(): Boolean {
            value = null
            return true
        }
    }

    private class PrefixCipher : TokenCipher {
        override fun encrypt(plainText: String): String =
            "encrypted:" + java.util.Base64.getEncoder().encodeToString(plainText.toByteArray(Charsets.UTF_8))
        override fun decrypt(envelope: String): String {
            require(envelope.startsWith("encrypted:"))
            val bytes = java.util.Base64.getDecoder().decode(envelope.removePrefix("encrypted:"))
            return String(bytes, Charsets.UTF_8)
        }
    }
}
