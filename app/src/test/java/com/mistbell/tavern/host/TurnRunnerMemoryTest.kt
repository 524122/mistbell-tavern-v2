package com.mistbell.tavern.host

import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.interop.WorldBook
import com.mistbell.tavern.data.interop.WorldBookEntry
import com.mistbell.tavern.data.interop.WorldBookJson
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
import com.mistbell.tavern.data.secure.SecretStore
import com.mistbell.tavern.data.story.StoryOptions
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 关闭记忆不能再发抽取请求。没选中的行动不能进世界书，也不能进抽取对话。
 *
 * 用本地假服务器，不打真实模型。
 */
class TurnRunnerMemoryTest {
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
    fun closedMemoryDoesNotExtract() = runTest { exercise(false) }

    @Test
    fun migratedNullMemoryDoesNotExtract() = runTest { exercise(null) }

    @Test
    fun openMemoryExtractsProseAndThePlayersChoice() = runTest { exercise(true) }

    @Test
    fun offPathUsersDoNotFillTheBatchOrClaimTheCurrentSource() =
        runTest {
            server.enqueue(sse("好。"))
            val inserted = mutableListOf<MemoryEntity>()
            val messages =
                listOf(
                    message(FIRST, "user", "你好"),
                    message(SECOND, "assistant", "在的", parentId = FIRST),
                    message(THIRD, "user", OFF_PATH, parentId = SECOND),
                )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val outcome =
                    TurnRunner(
                        host(true, messages, leafId = SECOND, insertedFacts = inserted),
                        scope,
                    ) { CLOCK }.send(request(), onPartial = {})
                assertNull(outcome.error)
                val main = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(main)
                assertFalse(contents(main!!.body.readUtf8()).contains(OFF_PATH))
                val extra = server.takeRequest(ABSENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNull(extra)
                assertTrue(inserted.isEmpty())
            } finally {
                scope.cancel()
            }
        }

    private suspend fun exercise(memoryEnabled: Boolean?) {
        server.enqueue(sse("好。"))
        if (memoryEnabled == true) server.enqueue(sse("好。"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val outcome =
                TurnRunner(host(memoryEnabled), scope) { CLOCK }.send(request(), onPartial = {})
            assertNull(outcome.error)
            val main = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
            assertNotNull(main)
            val mainText = contents(main!!.body.readUtf8())
            assertTrue(mainText.contains(STAY))
            assertFalse(mainText.contains(DOCK))
            assertFalse(mainText.contains(REJECTED))
            val extraWait = if (memoryEnabled == true) PRESENT_WAIT_MS else ABSENT_WAIT_MS
            val extra = server.takeRequest(extraWait, TimeUnit.MILLISECONDS)
            if (memoryEnabled == true) {
                assertNotNull(extra)
                val extractText = contents(extra!!.body.readUtf8())
                assertTrue(extractText.contains("assistant: $PROSE"))
                assertTrue(extractText.contains("user: $CHOSEN"))
                assertFalse(extractText.contains(REJECTED))
            } else {
                assertNull(extra)
            }
        } finally {
            scope.cancel()
        }
    }

    private fun request() =
        SendRequest(
            conversationId = CONVERSATION,
            characterId = CHARACTER,
            card = CharacterCard(name = "掌柜"),
            text = CHOSEN,
        )

    private fun host(
        memoryEnabled: Boolean?,
        messages: List<MessageEntity> = seed(),
        leafId: Long? = THIRD,
        insertedFacts: MutableList<MemoryEntity> = mutableListOf(),
    ): TurnHost {
        val conversation =
            ConversationEntity(
                id = CONVERSATION,
                characterId = CHARACTER,
                createdAt = CLOCK,
                updatedAt = CLOCK,
                activeLeafMessageId = leafId,
                memoryEnabled = memoryEnabled,
            )
        val provider =
            ProviderEntity(
                id = PROVIDER,
                name = "本地",
                baseUrl = server.url("/v1").toString(),
                model = "test-model",
                createdAt = CLOCK,
            )
        return TurnHost(
            chat = ChatRepository(FakeConversationDao(conversation), FakeMessageDao(messages)),
            providers = ProviderRepository(FakeProviderDao(provider), FakeSecrets()),
            books = WorldBookRepository(FakeWorldBookDao(storedBook())),
            settings = SettingsRepository(FakeSettingsDao()),
            memories = MemoryRepository(FakeMemoryDao(insertedFacts)),
            bindings = BindingRepository(FakeBindingDao()),
            ledgers = LedgerRepository(FakeLedgerDao()),
            httpClient =
                OkHttpClient
                    .Builder()
                    .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .build(),
        )
    }

    private fun seed(): List<MessageEntity> {
        val reply = PROSE + "\n" + StoryOptions.OPEN + "\n- " + REJECTED + "\n- " + CHOSEN + "\n```"
        return listOf(
            message(FIRST, "user", "你好"),
            message(SECOND, "user", "我再看看", parentId = FIRST),
            message(THIRD, "assistant", reply, parentId = SECOND),
        )
    }

    private fun message(
        id: Long,
        role: String,
        content: String,
        parentId: Long? = null,
    ) = MessageEntity(
        id = id,
        conversationId = CONVERSATION,
        role = role,
        content = content,
        createdAt = id,
        parentId = parentId,
    )

    private fun storedBook(): WorldBookEntity {
        val book =
            WorldBook(
                name = "港口",
                entries =
                    listOf(
                        WorldBookEntry(uid = UID_DOCK, keys = listOf("码头"), content = DOCK),
                        WorldBookEntry(uid = UID_STAY, keys = listOf("留在"), content = STAY),
                    ),
            )
        return WorldBookEntity(
            id = BOOK,
            characterId = CHARACTER,
            bookJson = WorldBookJson.bookJson(book),
            createdAt = CLOCK,
            updatedAt = CLOCK,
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

    private class FakeConversationDao(private var conversation: ConversationEntity) : ConversationDao {
        override fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ConversationEntity? = conversation.takeIf { it.id == id }

        override suspend fun upsert(entity: ConversationEntity): Long = error(entity.title)

        override suspend fun touch(
            id: Long,
            updatedAt: Long,
        ) = error("$id $updatedAt")

        override suspend fun setLeaf(
            id: Long,
            leafId: Long,
            updatedAt: Long,
        ) {
            if (conversation.id == id) {
                conversation = conversation.copy(activeLeafMessageId = leafId, updatedAt = updatedAt)
            }
        }

        override suspend fun deleteById(id: Long) = error("$id")
    }

    private class FakeMessageDao(seed: List<MessageEntity>) : MessageDao {
        private val rows = seed.toMutableList()
        private var nextId = seed.maxOf { it.id } + 1

        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> = emptyFlow()

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> {
            return rows.filter { it.conversationId == conversationId }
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
    }

    private class FakeProviderDao(private val provider: ProviderEntity) : ProviderDao {
        override fun observeAll(): Flow<List<ProviderEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ProviderEntity? = provider.takeIf { it.id == id }

        override suspend fun getFirstEnabled(): ProviderEntity = provider

        override suspend fun upsert(entity: ProviderEntity): Long = error(entity.name)

        override suspend fun deleteById(id: Long) = error("$id")
    }

    private class FakeSecrets : SecretStore {
        override fun put(
            key: String,
            value: String,
        ) = error(key)

        override fun get(key: String): String = API_KEY

        override fun delete(key: String) = error(key)
    }

    private class FakeSettingsDao : SettingsDao {
        override suspend fun getValue(key: String): String? = null

        override fun observeValue(key: String): Flow<String?> = emptyFlow()

        override suspend fun upsert(entity: SettingEntity) = error(entity.key)

        override suspend fun deleteByKey(key: String) = error(key)
    }

    private class FakeWorldBookDao(private val book: WorldBookEntity) : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? {
            return book.takeIf { it.characterId == characterId }
        }

        override suspend fun getById(id: Long): WorldBookEntity? = book.takeIf { it.id == id }

        override suspend fun upsert(entity: WorldBookEntity): Long = error(entity.bookJson)

        override suspend fun deleteByCharacter(characterId: Long) = error("$characterId")
    }

    private class FakeBindingDao : BindingDao {
        override suspend fun insert(entity: BindingEntity): Long = error(entity.kind)

        override suspend fun firstEnabled(
            conversationId: Long,
            kind: String,
        ): BindingEntity? {
            check(conversationId != 0L || kind.isNotEmpty())
            return null
        }
    }

    private class FakeLedgerDao : LedgerDao {
        override suspend fun insert(entity: LedgerEntity): Long = entity.turnId

        override suspend fun latest(
            conversationId: Long,
            phase: String,
        ): LedgerEntity? {
            check(conversationId != 0L || phase.isNotEmpty())
            return null
        }
    }

    private class FakeMemoryDao(
        private val inserted: MutableList<MemoryEntity> = mutableListOf(),
    ) : MemoryDao {
        override suspend fun listByConversation(conversationId: Long): List<MemoryEntity> {
            check(conversationId != 0L)
            return inserted.filter { it.conversationId == conversationId }
        }

        override suspend fun insert(entity: MemoryEntity): Long {
            inserted += entity
            return inserted.size.toLong()
        }

        override suspend fun setStatus(
            id: Long,
            status: String,
            updatedAt: Long,
        ) = error("$id $status $updatedAt")
    }

    private companion object {
        const val CONVERSATION = 1L
        const val CHARACTER = 1L
        const val PROVIDER = 1L
        const val BOOK = 1L
        const val CLOCK = 10L
        const val FIRST = 1L
        const val SECOND = 2L
        const val THIRD = 3L
        const val UID_DOCK = 1
        const val UID_STAY = 2
        const val PROSE = "店里只有一盏灯。"
        const val CHOSEN = "留在店里"
        const val REJECTED = "去码头"
        const val DOCK = "码头很吵。"
        const val STAY = "人留了下来。"
        const val OFF_PATH = "弃支去了码头"
        const val API_KEY = "sk-test"
        const val TIMEOUT_SECONDS = 2L
        const val PRESENT_WAIT_MS = 5000L
        const val ABSENT_WAIT_MS = 1000L
    }
}
