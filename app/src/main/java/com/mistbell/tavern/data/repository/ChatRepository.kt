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
    internal val conversationDao: ConversationDao,
    internal val messageDao: MessageDao,
    internal val transactions: TransactionRunner = ImmediateTransactions,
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

    /**
     * 读父节点、插入、改叶节点放在同一个事务里。
     *
     * 插入成功但叶节点没写上时，列表能看到这条消息，下一轮提示词却会沿旧叶子把它跳过。
     */
    suspend fun appendMessage(
        conversationId: Long,
        role: MessageRole,
        content: String,
        traceJson: String? = null,
        createdAt: Long = System.currentTimeMillis(),
    ): Long =
        transactions {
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
            id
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

/**
 * 会话里还没有消息时，才渲染并写入这一句。
 *
 * EXISTS 不读正文和溯源。渲染放在确认之后：长对话打开时不用把开场白再算一遍。
 * 检查和写入包在同一个事务里，两个空会话同时打开也不会写成两句。
 * 不用进程级的锁，别的会话不用在这里排队。
 * 界面不要直接查 [ChatRepository.messageDao]。
 */
internal suspend fun ChatRepository.insertIfEmpty(
    conversationId: Long,
    role: MessageRole,
    content: () -> String,
): Long? {
    return transactions {
        val text = if (messageDao.hasAnyMessage(conversationId)) "" else content().trim()
        if (text.isEmpty()) null else appendMessage(conversationId, role, text)
    }
}
