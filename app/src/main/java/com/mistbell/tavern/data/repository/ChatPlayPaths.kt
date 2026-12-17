package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.chat.ActivePath
import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.MessageDao

/**
 * 真实库上的路径来源：从会话活跃叶沿 parent 链取根到叶的 id。
 *
 * 拆成独立的类，ChatRepository 不再膨胀；假 DAO 的单测可以直接替换路径来源验证分支隔离。
 */
class ChatPlayPaths(
    private val conversations: ConversationDao,
    private val messageDao: MessageDao,
) : PlayPathSource {
    override suspend fun activePathIds(conversationId: Long): List<Long> {
        val messages = messageDao.listByConversation(conversationId)
        val leaf = conversations.getById(conversationId)?.activeLeafMessageId
        return ActivePath.of(messages, leaf).map { it.id }
    }

    override suspend fun activeLeafId(conversationId: Long): Long? {
        return conversations.getById(conversationId)?.activeLeafMessageId
    }
}
