package com.mistbell.tavern.eval.story

import com.mistbell.tavern.data.local.dao.BindingDao
import com.mistbell.tavern.data.local.dao.LedgerDao
import com.mistbell.tavern.data.local.dao.MemoryDao
import com.mistbell.tavern.data.local.dao.ProviderDao
import com.mistbell.tavern.data.local.dao.SettingsDao
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity
import com.mistbell.tavern.data.secure.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 评测用的其余依赖：一个假提供商、一份假设置与空的世界书、记忆、账本。
 *
 * 记忆关掉：抽取会另发请求，评测要的是一轮一个请求，抽取本身另有基线。
 */
internal class StoryEvalProviders(
    private val provider: ProviderEntity,
) : ProviderDao {
    override fun observeAll(): Flow<List<ProviderEntity>> = MutableStateFlow(listOf(provider))

    override suspend fun getById(id: Long): ProviderEntity? = provider.takeIf { it.id == id }

    override suspend fun getFirstEnabled(): ProviderEntity? = provider

    override suspend fun upsert(entity: ProviderEntity): Long = entity.id

    override suspend fun deleteById(id: Long) = Unit
}

internal class StoryEvalSettings : SettingsDao {
    private val values = mutableMapOf<String, String?>()

    override suspend fun getValue(key: String): String? = values[key]

    override fun observeValue(key: String): Flow<String?> = MutableStateFlow(values[key])

    override suspend fun upsert(entity: SettingEntity) {
        values[entity.key] = entity.value
    }

    override suspend fun deleteByKey(key: String) {
        values.remove(key)
    }

    override suspend fun listAll(): List<SettingEntity> = error("unused")

    override suspend fun deleteAll() = error("unused")
}

internal class StoryEvalMemories : MemoryDao {
    val rows = mutableListOf<MemoryEntity>()

    override suspend fun listByConversation(conversationId: Long): List<MemoryEntity> {
        return rows.filter { it.conversationId == conversationId }
    }

    override suspend fun insert(entity: MemoryEntity): Long {
        rows += entity
        return entity.id
    }

    override suspend fun setStatus(
        id: Long,
        status: String,
        updatedAt: Long,
    ) = Unit

    override suspend fun setStatusIf(
        id: Long,
        status: String,
        requiredStatus: String,
        updatedAt: Long,
    ): Int = 0
}

internal class StoryEvalBooks : WorldBookDao {
    override suspend fun getByCharacter(characterId: Long): WorldBookEntity? = null

    override suspend fun getById(id: Long): WorldBookEntity? = null

    override suspend fun upsert(entity: WorldBookEntity): Long = entity.id

    override suspend fun deleteByCharacter(characterId: Long) = Unit

    override suspend fun listAll(): List<WorldBookEntity> = error("unused")

    override suspend fun deleteAll() = error("unused")
}

internal class StoryEvalBindings : BindingDao {
    override suspend fun insert(entity: BindingEntity): Long = entity.id

    override suspend fun firstEnabled(
        conversationId: Long,
        kind: String,
    ): BindingEntity? = null

    override suspend fun listAll(): List<BindingEntity> = error("unused")
}

internal class StoryEvalLedgers : LedgerDao {
    val rows = mutableListOf<LedgerEntity>()

    override suspend fun insert(entity: LedgerEntity): Long {
        rows += entity
        return entity.id
    }

    override suspend fun latest(
        conversationId: Long,
        phase: String,
    ): LedgerEntity? = rows.lastOrNull { it.conversationId == conversationId && it.phase == phase }

    override suspend fun listAll(): List<LedgerEntity> = error("unused")
}

internal class StoryEvalSecrets(
    private val key: String,
) : SecretStore {
    override fun put(
        key: String,
        value: String,
    ) = Unit

    override fun get(key: String): String? = this.key

    override fun delete(key: String) = Unit
}
