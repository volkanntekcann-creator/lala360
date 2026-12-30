package com.lala360.app

import android.content.SharedPreferences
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

    @Test fun clearRemovesEncryptedSessionButPreservesSharedPreferencesAccountBinding() {
        val preferences = InMemorySharedPreferences(
            mapOf(
                SharedPreferencesAuthSessionStore.ENCRYPTED_AUTH_SESSION to "encrypted:existing",
                "auth_bound_user_id" to "google:user-a"
            )
        )
        val store = SharedPreferencesAuthSessionStore(preferences)

        assertTrue(store.clearEncryptedSession())
        assertNull(preferences.getString(SharedPreferencesAuthSessionStore.ENCRYPTED_AUTH_SESSION, null))
        assertEquals("google:user-a", preferences.getString("auth_bound_user_id", null))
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

    private class FakeStore(var value: String? = null) : AuthSessionStore {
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

    private class InMemorySharedPreferences(
        initialValues: Map<String, Any?> = emptyMap()
    ) : SharedPreferences {
        private val values = initialValues.toMutableMap()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = MemoryEditor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

        private inner class MemoryEditor : SharedPreferences.Editor {
            private val updates = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = update(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor =
                update(key, values?.toMutableSet())
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = update(key, value)
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = update(key, value)
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = update(key, value)
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = update(key, value)
            override fun remove(key: String): SharedPreferences.Editor {
                updates.remove(key)
                removals.add(key)
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }
            override fun commit(): Boolean {
                if (clearAll) values.clear()
                removals.forEach(values::remove)
                updates.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
                return true
            }
            override fun apply() { commit() }

            private fun update(key: String, value: Any?): SharedPreferences.Editor {
                removals.remove(key)
                updates[key] = value
                return this
            }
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
