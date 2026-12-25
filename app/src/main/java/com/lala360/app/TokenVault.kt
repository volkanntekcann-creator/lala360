package com.lala360.app

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.util.Base64

internal interface TokenCipher {
    fun encrypt(plainText: String): String
    fun decrypt(envelope: String): String
}

internal interface TokenVaultStore {
    fun encryptedToken(): String?
    fun pendingEncryptedToken(): String?
    fun legacyToken(): String?
    fun writePendingEncrypted(envelope: String): Boolean
    fun promotePendingEncrypted(): Boolean
    fun discardPendingEncrypted(): Boolean
    fun removeLegacy(): Boolean
}

internal class TokenVault(
    private val store: TokenVaultStore,
    private val cipher: TokenCipher
) {
    fun load(): String? {
        store.encryptedToken()?.let {
            val token = cipher.decrypt(it)
            // A previous save may have committed the encrypted token while legacy
            // cleanup failed. Retry cleanup without making the valid token unusable.
            store.removeLegacy()
            return token
        }
        val legacy = store.legacyToken() ?: return null
        val envelope = cipher.encrypt(legacy)
        check(cipher.decrypt(envelope) == legacy) {
            "Şifreli token doğrulanamadı; eski kayıt korundu."
        }
        try {
            check(store.writePendingEncrypted(envelope)) {
                "Token güvenli alana yazılamadı; eski kayıt korundu."
            }
            val staged = store.pendingEncryptedToken()
                ?: error("Geçici şifreli token bulunamadı; eski kayıt korundu.")
            check(cipher.decrypt(staged) == legacy) {
                "Geçici şifreli token doğrulanamadı; eski kayıt korundu."
            }
            check(store.promotePendingEncrypted()) {
                "Şifreli token etkinleştirilemedi; eski kayıt korundu."
            }
            check(store.encryptedToken()?.let(cipher::decrypt) == legacy) {
                "Etkin şifreli token doğrulanamadı; eski kayıt korundu."
            }
        } catch (error: Exception) {
            store.discardPendingEncrypted()
            throw error
        }
        // The verified encrypted token is already committed. Legacy cleanup is
        // best-effort and retried on the next load; it must not hide a usable token.
        store.removeLegacy()
        return legacy
    }

    fun save(token: String): Boolean {
        require(token.isNotBlank()) { "Bağlantı anahtarı boş olamaz." }
        val envelope = cipher.encrypt(token)
        if (cipher.decrypt(envelope) != token) return false
        return try {
            if (!store.writePendingEncrypted(envelope)) return false
            val staged = store.pendingEncryptedToken() ?: return false
            if (runCatching { cipher.decrypt(staged) }.getOrNull() != token) return false
            // The exact staged envelope was decrypted and verified above. Promotion
            // atomically copies those bytes into the active key, so no fallible
            // post-promotion decrypt is allowed to turn a committed token into a false failure.
            if (!store.promotePendingEncrypted()) return false
            // Promotion commits the new token. Legacy cleanup is best-effort and
            // retried on load; it must not report a committed save as a failure.
            store.removeLegacy()
            true
        } catch (_: Exception) {
            false
        } finally {
            // A failed staging/promotion must not leave an uncommitted secret behind.
            store.discardPendingEncrypted()
        }
    }
}

internal class SharedPreferencesTokenVaultStore(
    private val preferences: SharedPreferences
) : TokenVaultStore {
    override fun encryptedToken(): String? =
        preferences.getString(ENCRYPTED_TOKEN_KEY, null)

    override fun pendingEncryptedToken(): String? =
        preferences.getString(PENDING_ENCRYPTED_TOKEN_KEY, null)

    override fun legacyToken(): String? =
        preferences.getString(LEGACY_TOKEN_KEY, null)

    override fun writePendingEncrypted(envelope: String): Boolean =
        preferences.edit().putString(PENDING_ENCRYPTED_TOKEN_KEY, envelope).commit()

    override fun promotePendingEncrypted(): Boolean {
        val pending = pendingEncryptedToken() ?: return false
        return preferences.edit()
            .putString(ENCRYPTED_TOKEN_KEY, pending)
            .remove(PENDING_ENCRYPTED_TOKEN_KEY)
            .commit()
    }

    override fun discardPendingEncrypted(): Boolean =
        preferences.edit().remove(PENDING_ENCRYPTED_TOKEN_KEY).commit()

    override fun removeLegacy(): Boolean =
        preferences.edit().remove(LEGACY_TOKEN_KEY).commit()

    companion object {
        const val LEGACY_TOKEN_KEY = "client_token"
        const val ENCRYPTED_TOKEN_KEY = "client_token_keystore_v1"
        const val PENDING_ENCRYPTED_TOKEN_KEY = "client_token_keystore_pending_v1"
    }
}

internal class AndroidKeystoreTokenCipher(
    private val alias: String = "lala360_client_token_v1"
) : TokenCipher {
    override fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val payload = cipher.iv + encrypted
        return ENVELOPE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(payload)
    }

    override fun decrypt(envelope: String): String {
        require(envelope.startsWith(ENVELOPE_PREFIX)) { "Token şifreleme biçimi desteklenmiyor." }
        val payload = Base64.getUrlDecoder().decode(envelope.removePrefix(ENVELOPE_PREFIX))
        require(payload.size > IV_LENGTH + GCM_TAG_BYTES) { "Şifreli token verisi eksik." }
        val iv = payload.copyOfRange(0, IV_LENGTH)
        val encrypted = payload.copyOfRange(IV_LENGTH, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val ENVELOPE_PREFIX = "LALA360-KS1:"
        const val IV_LENGTH = 12
        const val GCM_TAG_BITS = 128
        const val GCM_TAG_BYTES = 16
    }
}
