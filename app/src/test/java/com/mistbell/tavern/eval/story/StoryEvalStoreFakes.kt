package com.mistbell.tavern.eval.story

import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 评测用的内存库：消息树、会话与玩法事件都在内存里。
 *
 * 事件追加、绑定只写一次、活跃叶可切换都按真库语义实现：
 * 评测要看的分支隔离与幂等，靠的就是这里不作弊。
 */
internal class StoryEvalMessages : MessageDao {
    val rows = mutableListOf<MessageEntity>()
    private var nextId = 1L

    override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> =
        MutableStateFlow(rows.filter { it.conversationId == conversationId })

    override suspend fun listByConversation(conversationId: Long): List<MessageEntity> {
        return rows.filter { it.conversationId == conversationId }
    }

    override suspend fun hasAnyMessage(conversationId: Long): Boolean {
        return rows.any { it.conversationId == conversationId }
    }

    override suspend fun insert(entity: MessageEntity): Long {
        val id = if (entity.id == 0L) nextId++ else entity.id
        rows.removeAll { it.id == id }
        rows += entity.copy(id = id)
        return id
    }

    override suspend fun updateContent(
        id: Long,
        content: String,
        traceJson: String?,
    ) {
        val index = rows.indexOfFirst { it.id == id }
        if (index < 0) return
        rows[index] = rows[index].copy(content = content, traceJson = traceJson)
    }

    override suspend fun deleteById(id: Long) {
        rows.removeAll { it.id == id }
    }

    override suspend fun updateParent(
        id: Long,
        parentId: Long?,
    ) = error("unused")
}

internal class StoryEvalConversations(
    private val conversation: ConversationEntity,
) : ConversationDao {
    var leaf: Long? = conversation.activeLeafMessageId

    override fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>> =
        MutableStateFlow(listOf(conversation.copy(activeLeafMessageId = leaf)))

    override suspend fun getById(id: Long): ConversationEntity? {
        return conversation.copy(activeLeafMessageId = leaf).takeIf { it.id == id }
    }

    override suspend fun upsert(entity: ConversationEntity): Long = entity.id

    override suspend fun touch(
        id: Long,
        updatedAt: Long,
    ) = Unit

    override suspend fun setLeaf(
        id: Long,
        leafId: Long,
        updatedAt: Long,
    ) {
        leaf = leafId
    }

    override suspend fun setPlayEnabled(
        id: Long,
        enabled: Boolean,
    ) = Unit

    override suspend fun deleteById(id: Long) = Unit
}

internal class StoryEvalPlays : PlayDao {
    val rows = mutableListOf<PlayEntryEntity>()
    private var nextId = 1L
    private var binding: StoryBindingEntity? = null

    override suspend fun list(conversationId: Long): List<PlayEntryEntity> =
        rows.filter { it.conversationId == conversationId }.sortedBy { it.id }

    override suspend fun insert(entity: PlayEntryEntity): Long {
        val id = if (entity.id == 0L) nextId++ else entity.id
        rows += entity.copy(id = id)
        return id
    }

    override suspend fun storyBinding(conversationId: Long): StoryBindingEntity? {
        return binding?.takeIf { it.conversationId == conversationId }
    }

    /** 绑定只写一次：已有绑定时保留原版本。 */
    override suspend fun bindStory(entity: StoryBindingEntity): Long {
        if (binding != null) return -1L
        binding = entity
        return 1L
    }
}
