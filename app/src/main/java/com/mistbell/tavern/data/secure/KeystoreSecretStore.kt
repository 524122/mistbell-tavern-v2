package com.mistbell.tavern.data.secure

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 用 Android Keystore 存放敏感值。
 *
 * 每个值一把 AES/GCM 密钥：密钥在 Keystore 里生成、不可导出，
 * 我们只把密文（iv 前置）存进私有 SharedPreferences。
 * 旧仓库用 androidx.security-crypto，但它已停更、行为不可控，所以自研
 * （参考纪律：观点性代码自己写）。
 */
class KeystoreSecretStore(context: Context) : SecretStore {
    private val storage: SharedPreferences =
        context.applicationContext.getSharedPreferences(STORAGE_NAME, Context.MODE_PRIVATE)

    private val keyStore: KeyStore =
        KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    override fun put(
        key: String,
        value: String,
    ) {
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey(key))
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val payload = cipher.iv + encrypted
        storage.edit().putString(key, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    override fun get(key: String): String? {
        val stored = storage.getString(key, null) ?: return null
        return decrypt(key, stored)
    }

    override fun delete(key: String) {
        storage.edit().remove(key).apply()
        if (keyStore.containsAlias(alias(key))) {
            keyStore.deleteEntry(alias(key))
        }
    }

    private fun decrypt(
        key: String,
        stored: String,
    ): String? {
        val payload = Base64.decode(stored, Base64.NO_WRAP)
        if (payload.size <= IV_LENGTH) return null
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        val spec = GCMParameterSpec(TAG_LENGTH_BITS, payload, 0, IV_LENGTH)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(key), spec)
        val plain = cipher.doFinal(payload, IV_LENGTH, payload.size - IV_LENGTH)
        return String(plain, Charsets.UTF_8)
    }

    private fun secretKey(key: String): SecretKey {
        val existing = keyStore.getKey(alias(key), null)
        if (existing is SecretKey) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias(key),
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private fun alias(key: String) = ALIAS_PREFIX + key

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        const val ALIAS_PREFIX = "mistbell_secret_"
        const val STORAGE_NAME = "mistbell_secrets"
        const val IV_LENGTH = 12
        const val TAG_LENGTH_BITS = 128
    }
}
