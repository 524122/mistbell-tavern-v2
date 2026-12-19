package com.mistbell.tavern.host

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.dao.BindingDao
import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.LedgerDao
import com.mistbell.tavern.data.local.dao.MemoryDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.dao.ProviderDao
import com.mistbell.tavern.data.local.dao.SettingsDao
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity
import com.mistbell.tavern.data.repository.BindingRepository
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.LedgerRepository
import com.mistbell.tavern.data.repository.MemoryRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.data.repository.setActiveLeaf
import com.mistbell.tavern.data.secure.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 重新生成：新回复挂在同一句玩家话下面，成为旧回复的兄弟。
 *
 * 旧回复不删：玩家随时能切回去。请求里也不该再有旧回复。
 */
class RegenerateTurnTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun regenerateMakesASiblingReplyAndKeepsTheOldOne() =
        runTest {
            server.enqueue(sse(NEW_REPLY))
            val host = host()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                // 先退到玩家那句话，新回复才会挂在它下面。
                assertTrue(host.chat.setActiveLeaf(CONVERSATION, PLAYER))
                val outcome =
                    TurnRunner(host, scope) { CLOCK }
                        .send(
                            SendRequest(
                                conversationId = CONVERSATION,
                                characterId = CHARACTER,
                                card = CharacterCard(name = "掌柜"),
                                text = PLAYER_TEXT,
                                regenerateFromMessageId = PLAYER,
                            ),
                            onPartial = {},
                        )

                assertNull(outcome.error)
                val messages = host.chat.listMessages(CONVERSATION)
                assertEquals(1, messages.count { it.role == "user" })
                // 同一句玩家话下面挂着两条回复：旧的还在，新的重生成。
                val replies = messages.filter { it.role == "assistant" && it.parentId == PLAYER }
                assertEquals(2, replies.size)
                assertEquals(OLD_REPLY, replies.first { it.id == OLD }.content)
                assertEquals(NEW_REPLY, replies.first { it.id != OLD }.content)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun theOldReplyIsNotSentAgain() =
        runTest {
            server.enqueue(sse(NEW_REPLY))
            val host = host()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                host.chat.setActiveLeaf(CONVERSATION, PLAYER)
                TurnRunner(host, scope) { CLOCK }
                    .send(
                        SendRequest(
                            conversationId = CONVERSATION,
                            characterId = CHARACTER,
                            card = CharacterCard(name = "掌柜"),
                            text = PLAYER_TEXT,
                            regenerateFromMessageId = PLAYER,
                        ),
                        onPartial = {},
                    )

                val request = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertTrue(request != null)
                val body = contents(request!!.body.readUtf8())
                assertTrue(body.contains(PLAYER_TEXT))
                assertFalse(body.contains(OLD_REPLY))
            } finally {
                scope.cancel()
            }
        }

    private fun host(): TurnHost {
        val provider =
            ProviderEntity(
                id = PROVIDER,
                name = "本地",
                baseUrl = server.url("/v1").toString(),
                model = "test-model",
                createdAt = CLOCK,
            )
        val conversation =
            ConversationEntity(
                id = CONVERSATION,
                characterId = CHARACTER,
                createdAt = CLOCK,
                updatedAt = CLOCK,
                activeLeafMessageId = OLD,
                memoryEnabled = false,
            )
        return TurnHost(
            chat = ChatRepository(FakeConversationDao(conversation), FakeMessageDao()),
            providers = ProviderRepository(FakeProviderDao(provider), FakeSecrets()),
            books = WorldBookRepository(FakeWorldBookDao()),
            settings = SettingsRepository(FakeSettingsDao()),
            memories = MemoryRepository(FakeMemoryDao()),
            bindings = BindingRepository(FakeBindingDao()),
            ledgers = LedgerRepository(FakeLedgerDao()),
            httpClient = OkHttpClient.Builder().build(),
        )
    }

    private fun contents(body: String): String {
        val messages = Json.parseToJsonElement(body).jsonObject.getValue("messages").jsonArray
        return messages.joinToString("\n") { element ->
            element.jsonObject.getValue("content").jsonPrimitive.content
        }
    }

    private fun sse(content: String): MockResponse {
        val event = """{"choices":[{"delta":{"content":"$content"}}]}"""
        return MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody("data: $event\n\ndata: [DONE]\n\n")
    }

    private class FakeConversationDao(private val conversation: ConversationEntity) : ConversationDao {
        private var leaf: Long? = conversation.activeLeafMessageId

        override fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>> = emptyFlow()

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

    private class FakeMessageDao : MessageDao {
        private val rows =
            mutableListOf(
                MessageEntity(
                    id = OPENING,
                    conversationId = CONVERSATION,
                    role = "assistant",
                    content = "「要买书，还是躲雨？」",
                    createdAt = 1L,
                    parentId = null,
                ),
                MessageEntity(
                    id = PLAYER,
                    conversationId = CONVERSATION,
                    role = "user",
                    content = PLAYER_TEXT,
                    createdAt = 2L,
                    parentId = OPENING,
                ),
                MessageEntity(
                    id = OLD,
                    conversationId = CONVERSATION,
                    role = "assistant",
                    content = OLD_REPLY,
                    createdAt = 3L,
                    parentId = PLAYER,
                ),
            )
        private var nextId = 4L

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

    private class FakeProviderDao(private val provider: ProviderEntity) : ProviderDao {
        override fun observeAll(): Flow<List<ProviderEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ProviderEntity? = provider.takeIf { it.id == id }

        override suspend fun getFirstEnabled(): ProviderEntity? = provider

        override suspend fun upsert(entity: ProviderEntity): Long = entity.id

        override suspend fun deleteById(id: Long) = error("$id")
    }

    private class FakeSecrets : SecretStore {
        override fun put(
            key: String,
            value: String,
        ) = error(key)

        override fun get(key: String): String = "sk-test"

        override fun delete(key: String) = error(key)
    }

    private class FakeSettingsDao : SettingsDao {
        override suspend fun getValue(key: String): String? = null

        override fun observeValue(key: String): Flow<String?> = emptyFlow()

        override suspend fun upsert(entity: SettingEntity) = error(entity.key)

        override suspend fun deleteByKey(key: String) = error(key)

        override suspend fun listAll(): List<SettingEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class FakeWorldBookDao : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? = null

        override suspend fun getById(id: Long): WorldBookEntity? = null

        override suspend fun upsert(entity: WorldBookEntity): Long = error(entity.bookJson)

        override suspend fun deleteByCharacter(characterId: Long) = error("$characterId")

        override suspend fun listAll(): List<WorldBookEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class FakeBindingDao : BindingDao {
        override suspend fun insert(entity: BindingEntity): Long = error(entity.kind)

        override suspend fun firstEnabled(
            conversationId: Long,
            kind: String,
        ): BindingEntity? = null

        override suspend fun listAll(): List<BindingEntity> = error("unused")
    }

    private class FakeLedgerDao : LedgerDao {
        override suspend fun insert(entity: LedgerEntity): Long = entity.turnId

        override suspend fun latest(
            conversationId: Long,
            phase: String,
        ): LedgerEntity? = null

        override suspend fun listAll(): List<LedgerEntity> = error("unused")
    }

    private class FakeMemoryDao : MemoryDao {
        override suspend fun listByConversation(conversationId: Long): List<MemoryEntity> = emptyList()

        override suspend fun insert(entity: MemoryEntity): Long = 1L

        override suspend fun setStatus(
            id: Long,
            status: String,
            updatedAt: Long,
        ) = error("$id")

        override suspend fun setStatusIf(
            id: Long,
            status: String,
            requiredStatus: String,
            updatedAt: Long,
        ): Int = error("$id")
    }

    private companion object {
        const val CONVERSATION = 1L
        const val CHARACTER = 1L
        const val PROVIDER = 1L
        const val CLOCK = 10L
        const val OPENING = 1L
        const val PLAYER = 2L
        const val OLD = 3L
        const val PLAYER_TEXT = "翻看旧账本"
        const val OLD_REPLY = "林岚说，你比看起来更会走路。"
        const val NEW_REPLY = "柜台上那本账本还翻着。"
        const val PRESENT_WAIT_MS = 5000L
    }
}
