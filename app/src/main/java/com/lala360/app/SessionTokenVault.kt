package com.lala360.app

import android.content.SharedPreferences
import org.json.JSONObject

internal data class LalaSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val accessExpiresAtEpochSeconds: Long,
    val refreshExpiresAtEpochSeconds: Long
)

internal interface SessionTokenStore {
    fun read(): String?
    fun write(value: String): Boolean
    fun clear(): Boolean
}

internal class SessionTokenVault(
    private val store: SessionTokenStore,
    private val cipher: TokenCipher
) {
    fun load(): LalaSession? {
        val envelope = store.read() ?: return null
        val json = JSONObject(cipher.decrypt(envelope))
        val session = LalaSession(
            accessToken = json.getString("accessToken"),
            refreshToken = json.getString("refreshToken"),
            userId = json.getString("userId"),
            accessExpiresAtEpochSeconds = json.getLong("accessExpiresAtEpochSeconds"),
            refreshExpiresAtEpochSeconds = json.getLong("refreshExpiresAtEpochSeconds")
        )
        validate(session)
        return session
    }

    fun save(session: LalaSession): Boolean {
        validate(session)
        val json = JSONObject()
            .put("accessToken", session.accessToken)
            .put("refreshToken", session.refreshToken)
            .put("userId", session.userId)
            .put("accessExpiresAtEpochSeconds", session.accessExpiresAtEpochSeconds)
            .put("refreshExpiresAtEpochSeconds", session.refreshExpiresAtEpochSeconds)
        val serialized = json.toString()
        val encrypted = cipher.encrypt(serialized)
        check(cipher.decrypt(encrypted) == serialized) { "Şifreli oturum doğrulanamadı." }
        return store.write(encrypted)
    }

    fun clear(): Boolean = store.clear()

    private fun validate(session: LalaSession) {
        require(
            session.accessToken.isNotBlank() &&
                session.refreshToken.isNotBlank() &&
                session.userId.isNotBlank() &&
                session.accessExpiresAtEpochSeconds > 0 &&
                session.refreshExpiresAtEpochSeconds > 0 &&
                session.refreshExpiresAtEpochSeconds >= session.accessExpiresAtEpochSeconds
        ) { "Geçersiz oturum bilgisi." }
    }

    companion object {
        fun create(preferences: SharedPreferences): SessionTokenVault {
            val store = SharedPreferencesSessionTokenStore(preferences)
            val cipher = AndroidKeystoreTokenCipher(SharedPreferencesSessionTokenStore.KEYSTORE_ALIAS)
            return SessionTokenVault(store, cipher)
        }
    }
}

internal class SharedPreferencesSessionTokenStore(
    private val preferences: SharedPreferences
) : SessionTokenStore {
    override fun read(): String? = preferences.getString(ENCRYPTED_SESSION_KEY, null)

    override fun write(value: String): Boolean =
        preferences.edit().putString(ENCRYPTED_SESSION_KEY, value).commit()

    override fun clear(): Boolean =
        preferences.edit().remove(ENCRYPTED_SESSION_KEY).commit()

    companion object {
        const val ENCRYPTED_SESSION_KEY = "lala_session_keystore_v1"
        const val KEYSTORE_ALIAS = "lala360_session_token_v1"
    }
}
