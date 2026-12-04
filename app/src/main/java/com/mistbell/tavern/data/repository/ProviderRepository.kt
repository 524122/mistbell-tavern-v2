package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.ProviderDao
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.secure.SecretStore
import kotlinx.coroutines.flow.Flow

/**
 * 提供商配置仓库。
 *
 * 地址与模型名进 Room；API key 只进 [SecretStore]（Android Keystore），
 * 库里不落明文。
 */
class ProviderRepository(
    private val dao: ProviderDao,
    private val secretStore: SecretStore,
) {
    fun observeAll(): Flow<List<ProviderEntity>> = dao.observeAll()

    suspend fun get(id: Long): ProviderEntity? = dao.getById(id)

    suspend fun firstEnabled(): ProviderEntity? = dao.getFirstEnabled()

    suspend fun save(entity: ProviderEntity): Long = dao.upsert(entity)

    suspend fun delete(id: Long) {
        dao.deleteById(id)
        secretStore.delete(secretKey(id))
    }

    fun putApiKey(
        id: Long,
        apiKey: String,
    ) = secretStore.put(secretKey(id), apiKey)

    fun apiKey(id: Long): String? = secretStore.get(secretKey(id))

    private fun secretKey(id: Long) = SECRET_PREFIX + id

    private companion object {
        const val SECRET_PREFIX = "provider_"
    }
}
