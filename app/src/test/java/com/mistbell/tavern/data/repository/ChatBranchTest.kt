package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 切分支只改活跃叶，不删消息。
 *
 * 原来那条路留在库里，切回去还能接着走；
 * 别的会话的消息不能被拿来当前叶。
 */
class ChatBranchTest {
    @Test
    fun switchingTheLeafMovesTheActivePath() =
        runTest {
            val repository = repository()

            assertTrue(repository.setActiveLeaf(CONVERSATION, 7L))

            assertEquals(7L, conversations.leaf)
            assertEquals(listOf(1L, 6L, 7L), repository.listActivePath(CONVERSATION).map { it.id })
        }

    @Test
    fun theOtherBranchIsNotOnTheActivePath() =
        runTest {
            val repository = repository()

            repository.setActiveLeaf(CONVERSATION, 7L)

            val path = repository.listActivePath(CONVERSATION)
            assertFalse(path.any { it.id == 5L })
            assertTrue(path.any { it.id == 6L })
            // 消息一条都没少：原路还在库里，随时能切回去。
            assertEquals(7, messages.rows.size)
        }

    @Test
    fun aMessageOfAnotherConversationIsRejected() =
        runTest {
            val repository = repository()
            messages.rows += message(9L, null, conversationId = OTHER)

            assertFalse(repository.setActiveLeaf(CONVERSATION, 9L))

            assertEquals(5L, conversations.leaf)
        }

    private fun repository(): ChatRepository {
        messages = MessageStore().apply { rows += seed() }
        conversations = ConversationStore()
        return ChatRepository(conversations, messages)
    }

    private lateinit var messages: MessageStore
    private lateinit var conversations: ConversationStore

    private class MessageStore : MessageDao {
        val rows = mutableListOf<MessageEntity>()
        private var nextId = 8L

        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> = emptyFlow()

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> {
            return rows.filter { it.conversationId == conversationId }
        }

        override suspend fun hasAnyMessage(conversationId: Long): Boolean {
            return rows.any { it.conversationId == conversationId }
        }

        override suspend fun insert(entity: MessageEntity): Long {
            val id = if (entity.id == 0L) nextId++ else entity.id
            rows += entity.copy(id = id)
            return id
        }

        override suspend fun updateContent(
            id: Long,
            content: String,
            traceJson: String?,
        ) = error("$id")

        override suspend fun deleteById(id: Long) = error("$id")

        override suspend fun updateParent(
            id: Long,
            parentId: Long?,
        ) = error("$id")
    }

    private class ConversationStore : ConversationDao {
        var leaf: Long? = 5L

        override fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ConversationEntity? {
            if (id != CONVERSATION) return null
            return ConversationEntity(
                id = CONVERSATION,
                characterId = CHARACTER,
                createdAt = NOW,
                updatedAt = NOW,
                activeLeafMessageId = leaf,
            )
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

    private companion object {
        const val CONVERSATION = 1L
        const val OTHER = 2L
        const val CHARACTER = 1L
        const val NOW = 5L

        /** 1 开场 → 2 我 → 3 角色 → 4 我 → 5 角色；另一条路 1 → 6 我 → 7 角色。 */
        fun seed(): List<MessageEntity> =
            listOf(
                message(1L, null, role = "assistant"),
                message(2L, 1L),
                message(3L, 2L, role = "assistant"),
                message(4L, 3L),
                message(5L, 4L, role = "assistant"),
                message(6L, 1L),
                message(7L, 6L, role = "assistant"),
            )

        fun message(
            id: Long,
            parentId: Long?,
            role: String = "user",
            conversationId: Long = CONVERSATION,
        ): MessageEntity =
            MessageEntity(
                id = id,
                conversationId = conversationId,
                role = role,
                content = id.toString(),
                createdAt = id,
                parentId = parentId,
            )
    }
}
