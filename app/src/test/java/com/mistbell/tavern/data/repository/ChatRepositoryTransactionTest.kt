package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 消息和叶节点要一起提交。
 *
 * 叶节点写失败时，事务把已经插入的消息也退回去。
 * 否则列表能看到这句话，下一轮提示词却还停在旧叶子上。
 */
class ChatRepositoryTransactionTest {
    @Test
    fun leafFailureRollsTheMessageBack() =
        runTest {
            val messages = MessageStore()
            val conversations = ConversationStore()
            val repository = ChatRepository(conversations, messages, rollback(messages, conversations))
            conversations.failSetLeaf = true

            val thrown =
                runCatching {
                    repository.appendMessage(CONVERSATION, MessageRole.USER, "在吗", createdAt = NOW)
                }.exceptionOrNull()

            assertEquals(LEAF_FAILED, thrown?.message)
            assertTrue(messages.rows.isEmpty())
            assertNull(conversations.leaf)
            assertTrue(repository.listMessages(CONVERSATION).isEmpty())
        }

    @Test
    fun appendCommitsTheMessageAndMovesTheLeaf() =
        runTest {
            val messages = MessageStore()
            val conversations = ConversationStore()
            val repository = ChatRepository(conversations, messages, rollback(messages, conversations))

            val first = repository.appendMessage(CONVERSATION, MessageRole.USER, "在吗", createdAt = NOW)
            val second = repository.appendMessage(CONVERSATION, MessageRole.USER, "第二句", createdAt = NOW)

            assertEquals(second, conversations.leaf)
            assertEquals(second, repository.conversation(CONVERSATION)?.activeLeafMessageId)
            val stored = repository.listMessages(CONVERSATION)
            assertEquals(listOf("在吗", "第二句"), stored.map { it.content })
            assertNull(stored[0].parentId)
            assertEquals(first, stored[1].parentId)
        }

    private fun rollback(
        messages: MessageStore,
        conversations: ConversationStore,
    ): TransactionRunner =
        object : TransactionRunner {
            override suspend fun <T> invoke(block: suspend () -> T): T {
                val savedRows = messages.snapshot()
                val savedLeaf = conversations.leaf
                val result = runCatching { block() }
                val thrown = result.exceptionOrNull()
                if (thrown != null) {
                    messages.restore(savedRows)
                    conversations.leaf = savedLeaf
                    throw thrown
                }
                return result.getOrThrow()
            }
        }

    private class MessageStore : MessageDao {
        val rows = mutableListOf<MessageEntity>()
        private var nextId = 1L

        fun snapshot(): List<MessageEntity> = rows.map { it.copy() }

        fun restore(saved: List<MessageEntity>) {
            rows.clear()
            rows += saved
        }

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
        ) = error("$id $content $traceJson")

        override suspend fun deleteById(id: Long) = error("$id")

        override suspend fun updateParent(
            id: Long,
            parentId: Long?,
        ) = error("unused")
    }

    private class ConversationStore : ConversationDao {
        var leaf: Long? = null
        var failSetLeaf = false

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
            if (failSetLeaf) error(LEAF_FAILED)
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
        const val CHARACTER = 1L
        const val NOW = 5L
        const val LEAF_FAILED = "叶节点写失败"
    }
}
