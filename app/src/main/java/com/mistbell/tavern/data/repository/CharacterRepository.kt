package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import kotlinx.coroutines.flow.Flow

/**
 * 角色仓库。
 *
 * 卡本体以 JSON 字符串存库（见 CharacterEntity 的说明），
 * 所以这里不做字段级映射，只负责存取与排序。
 */
class CharacterRepository(private val dao: CharacterDao) {
    fun observeAll(): Flow<List<CharacterEntity>> = dao.observeAll()

    suspend fun get(id: Long): CharacterEntity? = dao.getById(id)

    suspend fun findByName(name: String): CharacterEntity? = dao.findByName(name)

    suspend fun save(entity: CharacterEntity): Long = dao.upsert(entity)

    suspend fun delete(id: Long) = dao.deleteById(id)

    suspend fun count(): Int = dao.count()
}
