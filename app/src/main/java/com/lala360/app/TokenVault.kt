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
    fun legacyToken(): String?
    fun writeEncrypted(envelope: String): Boolean
    fun removeLegacy(): Boolean
}

internal class TokenVault(
    private val store: TokenVaultStore,
    private val cipher: TokenCipher
) {
    fun load(): String? {
        store.encryptedToken()?.let { return cipher.decrypt(it) }
        val legacy = store.legacyToken() ?: return null
        val envelope = cipher.encrypt(legacy)
        check(store.writeEncrypted(envelope)) {
            "Token güvenli alana yazılamadı; eski kayıt korundu."
        }
        check(cipher.decrypt(envelope) == legacy) {
            "Şifreli token doğrulanamadı; eski kayıt korundu."
        }
        check(store.removeLegacy()) {
            "Token şifrelendi ancak eski kayıt kaldırılamadı; eski kayıt korundu."
        }
        return legacy
    }

    fun save(token: String): Boolean {
        require(token.isNotBlank()) { "Bağlantı anahtarı boş olamaz." }
        val envelope = cipher.encrypt(token)
        if (!store.writeEncrypted(envelope)) return false
        check(cipher.decrypt(envelope) == token) { "Şifreli token doğrulanamadı." }
        return store.removeLegacy()
    }
}

internal class SharedPreferencesTokenVaultStore(
    private val preferences: SharedPreferences
) : TokenVaultStore {
    override fun encryptedToken(): String? =
        preferences.getString(ENCRYPTED_TOKEN_KEY, null)

    override fun legacyToken(): String? =
        preferences.getString(LEGACY_TOKEN_KEY, null)

    override fun writeEncrypted(envelope: String): Boolean =
        preferences.edit().putString(ENCRYPTED_TOKEN_KEY, envelope).commit()

    override fun removeLegacy(): Boolean =
        preferences.edit().remove(LEGACY_TOKEN_KEY).commit()

    companion object {
        const val LEGACY_TOKEN_KEY = "client_token"
        const val ENCRYPTED_TOKEN_KEY = "client_token_keystore_v1"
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
