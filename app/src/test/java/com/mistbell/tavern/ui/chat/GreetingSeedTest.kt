package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.prompt.MacroContext
import com.mistbell.tavern.data.prompt.PromptBuilder
import com.mistbell.tavern.data.prompt.PromptRequest
import com.mistbell.tavern.data.prompt.PromptRoles
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.insertIfEmpty
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 开场白要变成会话里的第一句，并随历史进入下一轮提示词。已经开始的对话不改写。 */
class GreetingSeedTest {
    @Test
    fun emptyConversationStoresTheRenderedGreetingAsTheFirstLine() =
        runTest {
            val chat = chat()
            val card = CharacterCard(name = "林岚", firstMessage = "你好，{{user}}。要买书，还是躲雨？")

            val id = requireNotNull(GreetingSeed.place(chat, CONVERSATION, card, USER))
            assertNull(GreetingSeed.place(chat, CONVERSATION, card, USER))
            val stored = chat.listMessages(CONVERSATION).single()
            assertEquals(id, stored.id)
            assertEquals(MessageRole.ASSISTANT.storageValue, stored.role)
            assertEquals("你好，旅人。要买书，还是躲雨？", stored.content)
            assertNull(stored.parentId)
            assertEquals(id, chat.conversation(CONVERSATION)?.activeLeafMessageId)
            val reply =
                chat.appendMessage(CONVERSATION, MessageRole.USER, "买书", createdAt = NOW)
            assertEquals(id, chat.listMessages(CONVERSATION).single { it.id == reply }.parentId)
        }

    @Test
    fun greetingEntersTheNextPromptAsHistory() =
        runTest {
            val chat = chat()
            val card = CharacterCard(name = "林岚", firstMessage = "「要买书，还是躲雨？」")
            GreetingSeed.place(chat, CONVERSATION, card, USER)

            val assembly =
                PromptBuilder.build(
                    PromptRequest(
                        card = card,
                        history = chat.listActivePath(CONVERSATION),
                        userInput = "买书",
                        macros = MacroContext.of(card, USER),
                    ),
                )

            val greeting =
                assembly.messages.single {
                    it.role == PromptRoles.ASSISTANT && it.content.contains("要买书，还是躲雨？")
                }
            assertTrue(greeting.content.contains("要买书，还是躲雨？"))
        }

    @Test
    fun startedConversationIsLeftAlone() =
        runTest {
            val chat = chat()
            val spoken = chat.appendMessage(CONVERSATION, MessageRole.USER, "在吗", createdAt = NOW)
            val card = CharacterCard(name = "林岚", firstMessage = "「要买书，还是躲雨？」")

            assertNull(GreetingSeed.place(chat, CONVERSATION, card, USER))

            val stored = chat.listMessages(CONVERSATION).single()
            assertEquals(spoken, stored.id)
            assertEquals("在吗", stored.content)
        }

    @Test
    fun blankGreetingIsNotStored() =
        runTest {
            val chat = chat()
            val card = CharacterCard(name = "林岚", firstMessage = "  \n ")

            assertNull(GreetingSeed.place(chat, CONVERSATION, card, USER))
            assertTrue(chat.listMessages(CONVERSATION).isEmpty())
        }

    @Test
    fun leafAlreadySetSkipsEveryRead() =
        runTest {
            val messages = Messages()
            val chat = ChatRepository(Conversations(), messages)
            chat.appendMessage(CONVERSATION, MessageRole.USER, "在吗", createdAt = NOW)
            chat.appendMessage(CONVERSATION, MessageRole.ASSISTANT, "在。", createdAt = NOW)
            messages.fullReads = 0
            messages.probes = 0
            val card = CharacterCard(name = "林岚", firstMessage = "「要买书，还是躲雨？」")

            assertNull(GreetingSeed.place(chat, CONVERSATION, card, USER, alreadyStarted = true))

            assertEquals(0, messages.fullReads)
            assertEquals(0, messages.probes)
            assertEquals(listOf("在吗", "在。"), messages.rows.map { it.content })
        }

    @Test
    fun existingMessagesDoNotRenderOrReadHistory() =
        runTest {
            val messages = Messages()
            val chat = ChatRepository(Conversations(), messages)
            chat.appendMessage(CONVERSATION, MessageRole.USER, "在吗", createdAt = NOW)
            chat.appendMessage(CONVERSATION, MessageRole.ASSISTANT, "在。", createdAt = NOW)
            messages.fullReads = 0
            messages.probes = 0
            var rendered = 0

            val id =
                chat.insertIfEmpty(CONVERSATION, MessageRole.ASSISTANT) {
                    rendered += 1
                    "不该出现"
                }

            assertNull(id)
            assertEquals(0, rendered)
            assertEquals(0, messages.fullReads)
            assertEquals(1, messages.probes)
            assertEquals(listOf("在吗", "在。"), messages.rows.map { it.content })
        }

    @Test
    fun failedInsertCanBeRetried() =
        runTest {
            val messages = Messages()
            messages.failInsert = true
            val chat = ChatRepository(Conversations(), messages)
            val card = CharacterCard(name = "林岚", firstMessage = "你好，{{user}}")
            var thrown: IllegalStateException? = null
            try {
                GreetingSeed.place(chat, CONVERSATION, card, USER)
            } catch (failure: IllegalStateException) {
                thrown = failure
            }
            assertEquals("库写不进去", thrown?.message)
            assertTrue(messages.rows.isEmpty())

            messages.failInsert = false
            val id = requireNotNull(GreetingSeed.place(chat, CONVERSATION, card, USER))
            assertEquals("你好，旅人", messages.rows.single().content)
            assertEquals(id, messages.rows.single().id)
        }

    @Test
    fun cancelledInsertEscapesAndCanBeRetried() =
        runTest {
            val messages = Messages()
            messages.cancelInsert = true
            val chat = ChatRepository(Conversations(), messages)
            val card = CharacterCard(name = "林岚", firstMessage = "你好")
            var thrown: CancellationException? = null
            try {
                GreetingSeed.place(chat, CONVERSATION, card, USER)
            } catch (cancelled: CancellationException) {
                thrown = cancelled
            }
            assertEquals("写入被取消", thrown?.message)
            assertTrue(messages.rows.isEmpty())

            messages.cancelInsert = false
            assertEquals(1L, requireNotNull(GreetingSeed.place(chat, CONVERSATION, card, USER)))
        }

    private fun chat(): ChatRepository = ChatRepository(Conversations(), Messages())

    private class Messages : MessageDao {
        val rows = mutableListOf<MessageEntity>()
        var fullReads = 0
        var probes = 0
        var failInsert = false
        var cancelInsert = false
        private var nextId = 1L

        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> = emptyFlow()

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> {
            fullReads += 1
            return rows.filter { it.conversationId == conversationId }
        }

        override suspend fun hasAnyMessage(conversationId: Long): Boolean {
            probes += 1
            return rows.any { it.conversationId == conversationId }
        }

        override suspend fun insert(entity: MessageEntity): Long {
            if (cancelInsert) throw CancellationException("写入被取消")
            if (failInsert) error("库写不进去")
            val id = if (entity.id == 0L) nextId++ else entity.id
            rows += entity.copy(id = id)
            return id
        }

        override suspend fun updateContent(
            id: Long,
            content: String,
            traceJson: String?,
        ) = Unit

        override suspend fun deleteById(id: Long) = Unit

        override suspend fun updateParent(
            id: Long,
            parentId: Long?,
        ) = error("unused")
    }

    private class Conversations : ConversationDao {
        var leaf: Long? = null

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
        const val CHARACTER = 1L
        const val NOW = 5L
        const val USER = "旅人"
    }
}
