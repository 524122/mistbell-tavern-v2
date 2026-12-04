package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import kotlinx.coroutines.flow.Flow

/**
 * 会话与消息仓库。
 *
 * 时间戳统一用毫秒；同一批写入可能撞上同一毫秒，
 * 所以消息排序以 id 作为并列时的第二关键字（旧的评测替身库踩过时间戳并列的问题）。
 */
class ChatRepository(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
) {
    fun observeConversations(characterId: Long): Flow<List<ConversationEntity>> {
        return conversationDao.observeByCharacter(characterId)
    }

    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>> {
        return messageDao.observeByConversation(conversationId)
    }

    suspend fun listMessages(conversationId: Long): List<MessageEntity> = messageDao.listByConversation(conversationId)

    suspend fun createConversation(
        characterId: Long,
        title: String,
    ): Long {
        val now = System.currentTimeMillis()
        val entity =
            ConversationEntity(
                characterId = characterId,
                title = title,
                createdAt = now,
                updatedAt = now,
            )
        return conversationDao.upsert(entity)
    }

    suspend fun appendMessage(
        conversationId: Long,
        role: MessageRole,
        content: String,
        traceJson: String? = null,
    ): Long {
        val entity =
            MessageEntity(
                conversationId = conversationId,
                role = role.storageValue,
                content = content,
                traceJson = traceJson,
                createdAt = System.currentTimeMillis(),
            )
        val id = messageDao.insert(entity)
        conversationDao.touch(conversationId, System.currentTimeMillis())
        return id
    }

    suspend fun updateMessage(
        id: Long,
        content: String,
        traceJson: String? = null,
    ) = messageDao.updateContent(id, content, traceJson)

    suspend fun deleteConversation(id: Long) = conversationDao.deleteById(id)
}
