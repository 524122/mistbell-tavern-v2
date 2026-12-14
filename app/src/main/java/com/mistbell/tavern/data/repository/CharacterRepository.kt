package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import kotlinx.coroutines.flow.Flow

/**
 * 角色仓库。
 *
 * 卡本体以 JSON 字符串存库（见 CharacterEntity 的说明），
 * 所以这里不做字段级映射，只负责存取与排序。
 *
 * @param transactions 生产环境传 [RoomTransactionRunner]，让角色和世界书一次提交。
 * 缺省的直接执行只给没有真正事务的单测用。
 */
class CharacterRepository(
    private val dao: CharacterDao,
    private val transactions: TransactionRunner = ImmediateTransactions,
) {
    fun observeAll(): Flow<List<CharacterEntity>> = dao.observeAll()

    suspend fun get(id: Long): CharacterEntity? = dao.getById(id)

    suspend fun findByName(name: String): CharacterEntity? = dao.findByName(name)

    suspend fun listWithoutPortrait(): List<CharacterEntity> = dao.listWithoutPortrait()

    suspend fun listPortraitKeys(): List<String> = dao.listPortraitKeys()

    /**
     * 新角色整行插入。已经在库里的角色只改名称、卡 JSON 和更新时间。
     *
     * 编辑页加载时立绘标识可能还是空的，启动迁移随后才写上新标识并删掉旧图。
     * 把加载时的整行写回去，标识会回到空，新图没有引用，下一轮清扫会删掉它。
     * 整行替换还会先删掉角色行，会话、消息和世界书跟着级联删除。
     */
    suspend fun save(entity: CharacterEntity): Long {
        if (entity.id != 0L && dao.getById(entity.id) != null) {
            dao.updateCard(entity.id, entity.name, entity.cardJson, entity.updatedAt)
            return entity.id
        }
        return dao.upsert(entity)
    }

    /**
     * 只在这一行还没有立绘标识时写上。
     * 返回 false 表示角色已经删了，或者用户已经写过别的标识。
     * 不用整行替换：替换会先删掉原行，会话、消息和世界书会跟着级联删除。
     */
    suspend fun assignPortraitKey(
        id: Long,
        key: String,
    ): Boolean = dao.assignPortraitKey(id, key) == 1

    suspend fun delete(id: Long) = dao.deleteById(id)

    suspend fun count(): Int = dao.count()

    /** 块里的写入一起提交。块抛错或进程在返回前被杀掉时，这些写入都不留下。 */
    suspend fun <T> transaction(block: suspend () -> T): T = transactions.invoke(block)
}
