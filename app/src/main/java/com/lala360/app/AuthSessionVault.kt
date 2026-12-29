package com.lala360.app

import org.json.JSONObject

internal data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val accessExpiresAtMillis: Long,
    val userId: String
)

internal interface AuthSessionStore {
    fun readEncryptedSession(): String?
    fun writeEncryptedSession(value: String): Boolean
    fun clearEncryptedSession(): Boolean
}

internal class AuthSessionVault(
    private val store: AuthSessionStore,
    private val cipher: TokenCipher
) {
    fun load(): AuthSession? {
        val encrypted = store.readEncryptedSession() ?: return null
        return try {
            decode(cipher.decrypt(encrypted))
        } catch (_: Exception) {
            null
        }
    }

    fun save(session: AuthSession): Boolean {
        if (session.accessToken.isBlank() || session.refreshToken.isBlank() ||
            session.userId.isBlank() || session.accessExpiresAtMillis <= 0L) return false
        return try {
            val plain = encode(session)
            val encrypted = cipher.encrypt(plain)
            if (cipher.decrypt(encrypted) != plain) return false
            store.writeEncryptedSession(encrypted)
        } catch (_: Exception) {
            false
        }
    }

    fun clear(): Boolean = store.clearEncryptedSession()

    private fun encode(session: AuthSession): String = JSONObject()
        .put("access_token", session.accessToken)
        .put("refresh_token", session.refreshToken)
        .put("access_expires_at_ms", session.accessExpiresAtMillis)
        .put("user_id", session.userId)
        .toString()

    private fun decode(value: String): AuthSession {
        val json = JSONObject(value)
        return AuthSession(
            accessToken = json.getString("access_token"),
            refreshToken = json.getString("refresh_token"),
            accessExpiresAtMillis = json.getLong("access_expires_at_ms"),
            userId = json.getString("user_id")
        ).also {
            require(it.accessToken.isNotBlank() && it.refreshToken.isNotBlank() &&
                it.userId.isNotBlank() && it.accessExpiresAtMillis > 0L)
        }
    }
}

internal class SharedPreferencesAuthSessionStore(
    private val preferences: android.content.SharedPreferences
) : AuthSessionStore {
    override fun readEncryptedSession(): String? =
        preferences.getString(ENCRYPTED_AUTH_SESSION, null)

    override fun writeEncryptedSession(value: String): Boolean =
        preferences.edit().putString(ENCRYPTED_AUTH_SESSION, value).commit()

    override fun clearEncryptedSession(): Boolean =
        preferences.edit().remove(ENCRYPTED_AUTH_SESSION).commit()

    companion object {
        const val ENCRYPTED_AUTH_SESSION = "google_auth_session_keystore_v1"
    }
}

internal fun isAccountBoundToSession(boundUserId: String?, sessionUserId: String): Boolean =
    sessionUserId.isNotBlank() && (boundUserId.isNullOrBlank() || boundUserId == sessionUserId)
