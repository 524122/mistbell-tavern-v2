package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookJson
import com.mistbell.tavern.data.interop.WorldBookParser
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.WorldBookEntity

/**
 * 世界书仓库。
 *
 * 存的是 [WorldBookJson] 的规范化形状，所以导出时原样写回就是酒馆认的字段名；
 * 读出来再解析一次即可，中间不需要第二套映射。
 */
class WorldBookRepository(private val dao: WorldBookDao) {
    /** 某张卡的世界书；没有或解析失败都返回 null。 */
    suspend fun getForCharacter(characterId: Long): WorldBook? {
        val entity = dao.getByCharacter(characterId) ?: return null
        return WorldBookParser.parse(entity.bookJson)
    }

    /** 会话绑定时只记这一行的 id。 */
    suspend fun idForCharacter(characterId: Long): Long? = dao.getByCharacter(characterId)?.id

    suspend fun getById(id: Long): WorldBook? {
        val entity = dao.getById(id) ?: return null
        return WorldBookParser.parse(entity.bookJson)
    }

    /**
     * 导入卡时调用：整本覆盖，卡里没有世界书就把已有的删掉。
     *
     * 必须覆盖而不是合并：重新导入同一张卡时，卡本身可能已经改过。
     */
    suspend fun replaceForCharacter(
        characterId: Long,
        book: WorldBook?,
    ) {
        if (book == null) {
            dao.deleteByCharacter(characterId)
            return
        }
        val now = System.currentTimeMillis()
        val existing = dao.getByCharacter(characterId)
        dao.upsert(
            WorldBookEntity(
                id = existing?.id ?: 0,
                characterId = characterId,
                bookJson = WorldBookJson.bookJson(book),
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
            ),
        )
    }

    /**
     * 懒回填：表里还没有这本书时才写入。
     *
     * 给 v2 时代导入的卡用——它们的 character_book 还躺在 card_json 里。
     * 已有行就不动，免得把之后重新导入的内容冲掉。
     */
    suspend fun ensureForCharacter(
        characterId: Long,
        book: WorldBook,
    ) {
        if (dao.getByCharacter(characterId) != null) return
        replaceForCharacter(characterId, book)
    }
}
