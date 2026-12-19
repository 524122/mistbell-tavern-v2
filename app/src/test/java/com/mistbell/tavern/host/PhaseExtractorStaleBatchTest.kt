package com.mistbell.tavern.host

import com.mistbell.tavern.core.Phase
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
import com.mistbell.tavern.data.play.EmptyPlayStore
import com.mistbell.tavern.data.repository.BindingRepository
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.LedgerRepository
import com.mistbell.tavern.data.repository.MemoryRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.TransactionRunner
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.data.secure.SecretStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 过期抽取批次保护：抽取请求发出后切到另一条分支，返回的事实、对照与写入都要丢掉。
 * 用最小假宿主直接驱动 PhaseExtractor，不经过 TurnRunner。
 */
class PhaseExtractorStaleBatchTest {
    @Test
    fun branchChangeAtExtractTransactionEntrySkipsBothWrites() {
        assertStaleAtTransactionEntry(Phase.EXTRACT, expectedRequests = 1, expectedLedgers = emptyList())
    }

    @Test
    fun branchChangeAtLinkTransactionEntryKeepsExtractAndSkipsLinkWrites() {
        assertStaleAtTransactionEntry(Phase.LINK, expectedRequests = 2, expectedLedgers = listOf(Phase.EXTRACT))
    }

    private fun assertStaleAtTransactionEntry(
        phase: Phase,
        expectedRequests: Int,
        expectedLedgers: List<Phase>,
    ) = runBlocking {
        val dao = ConversationDaoStub(leaf = 4L)
        val ledgers = LedgerDaoStub()
        val memories = mutableListOf(existingPreference())
        val transactions =
            object : TransactionRunner {
                private var next = Phase.EXTRACT

                override suspend fun <T> invoke(block: suspend () -> T): T {
                    if (next == phase) dao.setLeaf(CONVERSATION, 5L, CLOCK)
                    next = Phase.LINK
                    return block()
                }
            }
        MockWebServer().use { server ->
            server.start()
            server.enqueue(sseContent(FACTS_JSON))
            server.enqueue(sseContent("""{"links":[{"new":1,"replaces":0}]}"""))
            val host = host(server, dao, memories, ledgers) {}.copy(transactions = transactions)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val done = CompletableDeferred<Unit>()
                PhaseExtractor(host, scope) { CLOCK }.enqueue(
                    ExtractJob(CONVERSATION, batch(), turnId = 3L, onDone = { done.complete(Unit) }),
                )
                withTimeout(5_000) { done.await() }
                assertEquals(expectedRequests, server.requestCount)
                assertEquals(expectedLedgers.map { it.name }, ledgers.saved.map { it.phase })
                assertEquals("active", memories.first().status)
                assertEquals(1 + expectedLedgers.size, memories.size)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun batchThatFallsOffTheActivePathWritesNothingAndSkipsLink() =
        runBlocking {
            val server = MockWebServer()
            server.start()
            server.enqueue(sseContent(FACTS_JSON))
            val dao = ConversationDaoStub(leaf = 4L)
            val inserted = mutableListOf<MemoryEntity>()
            val host = host(server, dao, inserted) { runBlocking { dao.setLeaf(CONVERSATION, 5L, CLOCK) } }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val done = CompletableDeferred<Unit>()
                PhaseExtractor(host, scope) { CLOCK }.enqueue(
                    ExtractJob(CONVERSATION, batch(), turnId = 1L, onDone = { done.complete(Unit) }),
                )
                withTimeout(5_000) { done.await() }

                assertEquals(1, server.requestCount)
                assertTrue(inserted.isEmpty())
            } finally {
                scope.cancel()
                server.shutdown()
            }
        }

    @Test
    fun batchStillOnTheActivePathWritesTheFactAndRunsLink() =
        runBlocking {
            val server = MockWebServer()
            server.start()
            server.enqueue(sseContent(FACTS_JSON))
            server.enqueue(sseContent("{\"links\":[]}"))
            val dao = ConversationDaoStub(leaf = 4L)
            val inserted = mutableListOf<MemoryEntity>()
            val host = host(server, dao, inserted) {}
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val done = CompletableDeferred<Unit>()
                PhaseExtractor(host, scope) { CLOCK }.enqueue(
                    ExtractJob(CONVERSATION, batch(), turnId = 1L, onDone = { done.complete(Unit) }),
                )
                withTimeout(5_000) { done.await() }

                assertEquals(2, server.requestCount)
                assertEquals(1, inserted.size)
                assertEquals("茶", inserted.single().objectText)
            } finally {
                scope.cancel()
                server.shutdown()
            }
        }

    private fun batch(): List<MessageEntity> =
        listOf(
            message(1L, "user", "我喜欢茶"),
            message(2L, "assistant", "记住了", parent = 1L),
            message(3L, "user", "还是喜欢茶"),
            message(4L, "assistant", "好", parent = 3L),
        )

    private fun host(
        server: MockWebServer,
        conversationDao: ConversationDaoStub,
        inserted: MutableList<MemoryEntity>,
        ledgers: LedgerDaoStub = LedgerDaoStub(),
        onRequest: () -> Unit,
    ): TurnHost {
        val provider =
            ProviderEntity(
                id = PROVIDER,
                name = "本地",
                baseUrl = server.url("/v1").toString(),
                model = "test-model",
                createdAt = CLOCK,
            )
        val messages =
            mutableListOf(
                message(1L, "user", "我喜欢茶"),
                message(2L, "assistant", "记住了", parent = 1L),
                message(3L, "user", "还是喜欢茶", parent = 2L),
                message(4L, "assistant", "好", parent = 3L),
                message(5L, "user", "换一条路", parent = 2L),
            )
        return TurnHost(
            chat = ChatRepository(conversationDao, MessageDaoStub(messages)),
            providers = ProviderRepository(ProviderDaoStub(provider), SecretsStub()),
            books = WorldBookRepository(WorldBookDaoStub()),
            settings = SettingsRepository(SettingsDaoStub()),
            memories = MemoryRepository(MemoryDaoStub(inserted)),
            bindings = BindingRepository(BindingDaoStub()),
            ledgers = LedgerRepository(ledgers),
            httpClient =
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        onRequest()
                        chain.proceed(chain.request())
                    }.connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .build(),
            play = EmptyPlayStore,
        )
    }

    private fun existingPreference(): MemoryEntity =
        MemoryEntity(
            id = 1L,
            conversationId = CONVERSATION,
            subject = "角色",
            relation = "likes",
            objectText = "咖啡",
            memoryType = "preference",
            status = "active",
            sourceMessageId = 1L,
            rawText = "角色喜欢咖啡",
            importance = 0.6,
            createdAt = CLOCK,
            updatedAt = CLOCK,
        )

    private fun sseContent(content: String): MockResponse {
        val escaped = content.replace("\\", "\\\\").replace("\"", "\\\"")
        val event = """{"choices":[{"delta":{"content":"$escaped"}}]}"""
        return MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody("data: $event\n\ndata: [DONE]\n\n")
    }

    private fun message(
        id: Long,
        role: String,
        content: String,
        parent: Long? = null,
    ): MessageEntity =
        MessageEntity(
            id = id,
            conversationId = CONVERSATION,
            role = role,
            content = content,
            createdAt = id,
            parentId = parent,
        )

    private class ConversationDaoStub(leaf: Long) : ConversationDao {
        private var conversation =
            ConversationEntity(
                id = CONVERSATION,
                characterId = 1L,
                createdAt = CLOCK,
                updatedAt = CLOCK,
                activeLeafMessageId = leaf,
                memoryEnabled = true,
            )

        override fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ConversationEntity? = conversation.takeIf { it.id == id }

        override suspend fun upsert(entity: ConversationEntity): Long = error(entity.title)

        override suspend fun touch(
            id: Long,
            updatedAt: Long,
        ) = Unit

        override suspend fun setLeaf(
            id: Long,
            leafId: Long,
            updatedAt: Long,
        ) {
            if (conversation.id == id) {
                conversation = conversation.copy(activeLeafMessageId = leafId, updatedAt = updatedAt)
            }
        }

        override suspend fun setPlayEnabled(
            id: Long,
            enabled: Boolean,
        ) = Unit

        override suspend fun deleteById(id: Long) = Unit
    }

    private class MessageDaoStub(private val rows: List<MessageEntity>) : MessageDao {
        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> = emptyFlow()

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> = rows

        override suspend fun hasAnyMessage(conversationId: Long): Boolean = rows.isNotEmpty()

        override suspend fun insert(entity: MessageEntity): Long = error("unused")

        override suspend fun updateContent(
            id: Long,
            content: String,
            traceJson: String?,
        ) = error("unused")

        override suspend fun deleteById(id: Long) = error("unused")

        override suspend fun updateParent(
            id: Long,
            parentId: Long?,
        ) = error("unused")
    }

    private class ProviderDaoStub(private val provider: ProviderEntity) : ProviderDao {
        override fun observeAll(): Flow<List<ProviderEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ProviderEntity? = provider.takeIf { it.id == id }

        override suspend fun getFirstEnabled(): ProviderEntity? = provider

        override suspend fun upsert(entity: ProviderEntity): Long = error("unused")

        override suspend fun deleteById(id: Long) = error("unused")
    }

    private class SecretsStub : SecretStore {
        override fun put(
            key: String,
            value: String,
        ) = error("unused")

        override fun get(key: String): String = "key"

        override fun delete(key: String) = error("unused")
    }

    private class SettingsDaoStub : SettingsDao {
        override suspend fun getValue(key: String): String? = null

        override fun observeValue(key: String): Flow<String?> = emptyFlow()

        override suspend fun upsert(entity: SettingEntity) = error("unused")

        override suspend fun deleteByKey(key: String) = error("unused")

        override suspend fun listAll(): List<SettingEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class WorldBookDaoStub : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? = null

        override suspend fun getById(id: Long): WorldBookEntity? = null

        override suspend fun upsert(entity: WorldBookEntity): Long = error("unused")

        override suspend fun deleteByCharacter(characterId: Long) = error("unused")

        override suspend fun listAll(): List<WorldBookEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class BindingDaoStub : BindingDao {
        override suspend fun insert(entity: BindingEntity): Long = error("unused")

        override suspend fun firstEnabled(
            conversationId: Long,
            kind: String,
        ): BindingEntity? = null

        override suspend fun listAll(): List<BindingEntity> = error("unused")
    }

    private class LedgerDaoStub : LedgerDao {
        val saved = mutableListOf<LedgerEntity>()

        override suspend fun insert(entity: LedgerEntity): Long {
            saved += entity
            return saved.size.toLong()
        }

        override suspend fun latest(
            conversationId: Long,
            phase: String,
        ): LedgerEntity? = null

        override suspend fun listAll(): List<LedgerEntity> = error("unused")
    }

    private class MemoryDaoStub(private val inserted: MutableList<MemoryEntity>) : MemoryDao {
        override suspend fun listByConversation(conversationId: Long): List<MemoryEntity> =
            inserted.filter { it.conversationId == conversationId }

        override suspend fun insert(entity: MemoryEntity): Long {
            inserted += entity
            return inserted.size.toLong()
        }

        override suspend fun setStatus(
            id: Long,
            status: String,
            updatedAt: Long,
        ) = error("unused")

        override suspend fun setStatusIf(
            id: Long,
            status: String,
            requiredStatus: String,
            updatedAt: Long,
        ): Int {
            val index = inserted.indexOfFirst { it.id == id && it.status == requiredStatus }
            if (index < 0) return 0
            inserted[index] = inserted[index].copy(status = status, updatedAt = updatedAt)
            return 1
        }
    }

    private companion object {
        const val CONVERSATION = 1L
        const val PROVIDER = 1L
        const val CLOCK = 10L
        const val TIMEOUT_SECONDS = 5L
        const val FACTS_JSON =
            "{\"facts\":[{\"subject\":\"角色\",\"relation\":\"likes\",\"object\":\"茶\"," +
                "\"type\":\"preference\",\"raw\":\"角色喜欢茶\",\"importance\":0.6}]}"
    }
}
