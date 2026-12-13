package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.chat.ActivePath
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

    /** 提示词用的历史。叶节点为空时就是整表顺序。 */
    suspend fun listActivePath(conversationId: Long): List<MessageEntity> {
        val conversation = conversationDao.getById(conversationId) ?: return emptyList()
        val messages = messageDao.listByConversation(conversationId)
        return ActivePath.of(messages, conversation.activeLeafMessageId)
    }

    suspend fun conversation(id: Long): ConversationEntity? = conversationDao.getById(id)

    /**
     * 新建会话。
     *
     * [memoryEnabled] 写成 0 或 1，不写空。空只留给迁移上来的旧会话，那些保持关闭。
     */
    suspend fun createConversation(
        characterId: Long,
        title: String,
        memoryEnabled: Boolean = true,
    ): Long {
        val now = System.currentTimeMillis()
        val entity =
            ConversationEntity(
                characterId = characterId,
                title = title,
                createdAt = now,
                updatedAt = now,
                memoryEnabled = memoryEnabled,
            )
        return conversationDao.upsert(entity)
    }

    suspend fun appendMessage(
        conversationId: Long,
        role: MessageRole,
        content: String,
        traceJson: String? = null,
        createdAt: Long = System.currentTimeMillis(),
    ): Long {
        val parentId = conversationDao.getById(conversationId)?.activeLeafMessageId
        val id =
            messageDao.insert(
                MessageEntity(
                    conversationId = conversationId,
                    role = role.storageValue,
                    content = content,
                    traceJson = traceJson,
                    createdAt = createdAt,
                    parentId = parentId,
                ),
            )
        conversationDao.setLeaf(conversationId, id, createdAt)
        return id
    }

    suspend fun updateMessage(
        id: Long,
        content: String,
        traceJson: String? = null,
    ) = messageDao.updateContent(id, content, traceJson)

    suspend fun deleteConversation(id: Long) = conversationDao.deleteById(id)

    /** 只改玩法开关。整行替换会把叶节点和记忆开关一起抹掉。 */
    suspend fun setPlayEnabled(
        id: Long,
        enabled: Boolean,
    ) = conversationDao.setPlayEnabled(id, enabled)
}
