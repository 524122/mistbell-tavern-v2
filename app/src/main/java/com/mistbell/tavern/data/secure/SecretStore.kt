package com.mistbell.tavern.data.secure

/**
 * 敏感值的存放处。
 *
 * API key 不进 Room，也不进普通设置项：只经这里读写。
 * 实现见 KeystoreSecretStore，走 Android Keystore，密钥不出设备。
 */
interface SecretStore {
    fun put(
        key: String,
        value: String,
    )

    fun get(key: String): String?

    fun delete(key: String)
}
