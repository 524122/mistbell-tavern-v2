package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.BindingDao
import com.mistbell.tavern.data.local.entity.BindingEntity

/** 会话和世界书的绑定。记的是书的行 id，不是条目快照。 */
class BindingRepository(private val dao: BindingDao) {
    suspend fun bindWorldBook(
        conversationId: Long,
        worldBookId: Long,
    ) {
        dao.insert(
            BindingEntity(
                conversationId = conversationId,
                kind = KIND_WORLD_BOOK,
                refId = worldBookId,
                enabled = true,
                position = 0,
            ),
        )
    }

    suspend fun worldBookId(conversationId: Long): Long? = dao.firstEnabled(conversationId, KIND_WORLD_BOOK)?.refId

    private companion object {
        const val KIND_WORLD_BOOK = "world_book"
    }
}
