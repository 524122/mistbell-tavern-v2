package com.mistbell.tavern.host

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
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
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.PlayStore
import com.mistbell.tavern.data.play.pendingCheck
import com.mistbell.tavern.data.repository.BindingRepository
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.LedgerRepository
import com.mistbell.tavern.data.repository.MemoryRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.data.secure.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Pipe
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 规则行动的叙述回合：行动消息已经在库里并由结算事务提交。
 * 叙述只重跑模型请求，不追加第二条行动消息、不重掷、不重复扣费。
 */
class ActionNarrationTest {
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
    fun narratingAnActionReusesItsMessageAndAcknowledgesTheCheck() =
        runTest {
            server.enqueue(sse("雨水冲散了痕迹。"))
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner = TurnRunner(host(play), scope) { CLOCK }
                val outcome = runner.narrate(narrateRequest(), onPartial = {})

                assertNull(outcome.error)
                val request = server.takeRequest(WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(request)
                val body = contents(request!!.body.readUtf8())
                assertEquals(1, Regex("辨认足迹").findAll(body).count())
                assertTrue(body.contains("你好"))
                assertTrue(body.contains(VIGOR_LINE))
                assertNull(play.pendingCheck(CONVERSATION))
                assertEquals(0, play.writes)
                val messages = runner.host.chat.listMessages(CONVERSATION)
                assertEquals(3, messages.size)
                assertEquals(SECOND, messages.last().parentId)
                assertTrue(messages.last().content.endsWith(VIGOR_LINE))
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun aFailedNarrationKeepsThePendingCheckForRetry() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(HTTP_UNAVAILABLE).setBody("down"))
            server.enqueue(sse("雨水冲散了痕迹。"))
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner = TurnRunner(host(play), scope) { CLOCK }
                val failed = runner.narrate(narrateRequest(), onPartial = {})
                assertNotNull(failed.error)
                assertEquals(VIGOR_LINE, play.pendingCheck(CONVERSATION)?.changes)
                assertEquals(2, runner.host.chat.listMessages(CONVERSATION).size)
                val first = server.takeRequest(WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(first)
                assertTrue(contents(first!!.body.readUtf8()).contains(VIGOR_LINE))

                val retried = runner.narrate(narrateRequest(), onPartial = {})

                assertNull(retried.error)
                val second = server.takeRequest(WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(second)
                assertTrue(contents(second!!.body.readUtf8()).contains(VIGOR_LINE))
                assertNull(play.pendingCheck(CONVERSATION))
                assertEquals(0, play.writes)
                val messages = runner.host.chat.listMessages(CONVERSATION)
                assertEquals(3, messages.size)
                assertEquals(1, messages.count { it.role == "user" && it.content == "辨认足迹" })
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun narratingAnActionThatIsNoLongerAtTheLeafIsRefused() =
        runTest {
            val moved = actionHistory() + message(THIRD, "user", "后来一句", parentId = SECOND)
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner = TurnRunner(host(play, messages = moved, leafId = THIRD), scope) { CLOCK }

                val outcome = runner.narrate(narrateRequest(), onPartial = {})

                assertEquals("这个行动已经不在当前分支的末尾，已刷新。", outcome.error)
                assertEquals(VIGOR_LINE, play.pendingCheck(CONVERSATION)?.changes)
                assertEquals(3, runner.host.chat.listMessages(CONVERSATION).size)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun stoppingANarrationBeforeTheResultLeavesTheCheckForTheNextTurn() =
        runTest {
            server.enqueue(sse("雨水冲散了痕迹。"))
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner = TurnRunner(host(play, openPartial = PARTIAL), scope) { CLOCK }
                val job =
                    launch {
                        val running = coroutineContext[Job] ?: error("no job")
                        runner.narrate(narrateRequest(), onPartial = { running.cancel() })
                    }
                job.join()

                assertTrue(job.isCancelled)
                assertEquals(VIGOR_LINE, play.pendingCheck(CONVERSATION)?.changes)
                val messages = runner.host.chat.listMessages(CONVERSATION)
                assertEquals(PARTIAL, messages.last().content)
                assertEquals(0, play.writes)

                // 半截回复已经成了新的叶，续讲走下一轮普通发送：不追加行动消息、不重新结算。
                val request = SendRequest(CONVERSATION, CHARACTER, CharacterCard(name = "掌柜"), CHOSEN)
                val next = runner.send(request, onPartial = {})
                assertNull(next.error)
                val body = server.takeRequest(WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(body)
                assertTrue(contents(body!!.body.readUtf8()).contains(VIGOR_LINE))
                assertNull(play.pendingCheck(CONVERSATION))
                assertEquals(0, play.writes)
                val stored = runner.host.chat.listMessages(CONVERSATION)
                assertEquals(5, stored.size)
                assertEquals(1, stored.count { it.role == "user" && it.content == "辨认足迹" })
                assertTrue(stored.last().content.endsWith(VIGOR_LINE))
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun stoppingANarrationAfterTheResultSentenceConsumesTheCheck() =
        runTest {
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner = TurnRunner(host(play, openPartial = PARTIAL + FIRST_TOKEN), scope) { CLOCK }
                val job =
                    launch {
                        val running = coroutineContext[Job] ?: error("no job")
                        runner.narrate(narrateRequest(), onPartial = { running.cancel() })
                    }
                job.join()

                assertTrue(job.isCancelled)
                assertNull(play.pendingCheck(CONVERSATION))
                val stored = runner.host.chat.listMessages(CONVERSATION).last()
                assertTrue(stored.content.contains(VIGOR_LINE))
                assertFalse(stored.content.contains(TOKEN_OPEN))
                assertEquals(0, play.writes)
            } finally {
                scope.cancel()
            }
        }

    private fun host(
        play: PlayStore,
        messages: List<MessageEntity> = actionHistory(),
        leafId: Long? = SECOND,
        openPartial: String? = null,
    ): TurnHost {
        val conversation =
            ConversationEntity(
                id = CONVERSATION,
                characterId = CHARACTER,
                createdAt = CLOCK,
                updatedAt = CLOCK,
                activeLeafMessageId = leafId,
                memoryEnabled = false,
                playEnabled = true,
            )
        val provider =
            ProviderEntity(
                id = PROVIDER,
                name = "本地",
                baseUrl = server.url("/v1").toString(),
                model = "test-model",
                createdAt = CLOCK,
            )
        var opened = false
        return TurnHost(
            chat = ChatRepository(TestConversations(conversation), TestMessages(messages)),
            providers = ProviderRepository(TestProviders(provider), TestSecrets()),
            books = WorldBookRepository(TestBooks()),
            settings = SettingsRepository(TestSettings()),
            memories = MemoryRepository(TestMemories()),
            bindings = BindingRepository(TestBindings()),
            ledgers = LedgerRepository(TestLedgers()),
            httpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        if (openPartial != null && !opened) {
                            opened = true
                            openEndedPartial(chain.request(), openPartial)
                        } else {
                            chain.proceed(chain.request())
                        }
                    }.build(),
            play = play,
        )
    }

    private fun actionHistory(): List<MessageEntity> =
        listOf(
            message(FIRST, "user", "你好"),
            message(SECOND, "user", "辨认足迹", parentId = FIRST),
        )

    private fun narrateRequest(): NarrateRequest =
        NarrateRequest(
            conversationId = CONVERSATION,
            characterId = CHARACTER,
            card = CharacterCard(name = "掌柜"),
            actionMessageId = SECOND,
        )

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

    private fun openEndedPartial(
        request: Request,
        content: String,
    ): Response {
        val pipe = Pipe(PIPE_BYTES)
        val sink = pipe.sink.buffer()
        val event = """{"choices":[{"delta":{"content":"$content"}}]}"""
        sink.writeUtf8("data: $event\n\n")
        sink.flush()
        val source = pipe.source.buffer()
        val type = "text/event-stream".toMediaType()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(HTTP_OK)
            .message("OK")
            .body(
                object : ResponseBody() {
                    override fun contentType() = type

                    override fun contentLength() = UNKNOWN_LENGTH

                    override fun source() = source
                },
            ).build()
    }

    private class NarratedPlayStore : PlayStore {
        private val checks = mutableListOf<StoredCheck>()
        private var nextId = 1L
        val writes: Int get() = written

        private var written = 0

        fun addPending(changes: String) {
            checks +=
                StoredCheck(
                    roll = ROLL,
                    difficulty = BuiltInPlay.DIFFICULTY,
                    modifier = MODIFIER,
                    success = false,
                    changes = changes,
                    id = nextId,
                    pendingPrompt = true,
                )
            nextId += 1
        }

        override suspend fun <T> transact(block: suspend PlayStore.() -> T): T = block()

        override suspend fun cells(conversationId: Long): List<StateCell> = listOf(StateCell(BuiltInPlay.VIGOR, VIGOR))

        override suspend fun latestCheck(conversationId: Long): StoredCheck? = checks.lastOrNull()

        override suspend fun pendingChecks(conversationId: Long): List<StoredCheck> = checks.filter { it.pendingPrompt }

        override suspend fun saveCell(write: CellWrite) {
            written += 1
        }

        override suspend fun saveCheck(write: CheckWrite): Long {
            written += 1
            return 0L
        }

        override suspend fun acknowledgeNarration(
            conversationId: Long,
            checkIds: List<Long>,
            assistantMessageId: Long,
            now: Long,
        ) {
            val targets = checkIds.toSet()
            for (index in checks.indices) {
                val current = checks[index]
                if (current.id in targets && current.pendingPrompt) {
                    checks[index] = current.copy(pendingPrompt = false)
                }
            }
        }

        private companion object {
            const val ROLL = 4
            const val MODIFIER = 8
            const val VIGOR = "70"
        }
    }

    private class TestConversations(
        private var conversation: ConversationEntity,
    ) : ConversationDao {
        override fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ConversationEntity? = conversation.takeIf { it.id == id }

        override suspend fun upsert(entity: ConversationEntity): Long = entity.id

        override suspend fun touch(
            id: Long,
            updatedAt: Long,
        ) {
            if (conversation.id == id) conversation = conversation.copy(updatedAt = updatedAt)
        }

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
        ) {
            if (conversation.id == id) conversation = conversation.copy(playEnabled = enabled)
        }

        override suspend fun deleteById(id: Long) = Unit
    }

    private class TestMessages(seed: List<MessageEntity>) : MessageDao {
        private val rows = seed.toMutableList()
        private var nextId = (seed.maxOfOrNull { it.id } ?: 0L) + 1L

        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> = emptyFlow()

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> =
            rows.filter { it.conversationId == conversationId }.toList()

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
        ) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) rows[index] = rows[index].copy(content = content, traceJson = traceJson)
        }

        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }

        override suspend fun updateParent(
            id: Long,
            parentId: Long?,
        ) = error("unused")
    }

    private class TestProviders(
        private val provider: ProviderEntity?,
    ) : ProviderDao {
        override fun observeAll(): Flow<List<ProviderEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ProviderEntity? = provider?.takeIf { it.id == id }

        override suspend fun getFirstEnabled(): ProviderEntity? = provider

        override suspend fun upsert(entity: ProviderEntity): Long = entity.id

        override suspend fun deleteById(id: Long) = Unit
    }

    private class TestSecrets : SecretStore {
        override fun put(
            key: String,
            value: String,
        ) = Unit

        override fun get(key: String): String = API_KEY

        override fun delete(key: String) = Unit
    }

    private class TestSettings : SettingsDao {
        override suspend fun getValue(key: String): String? = null

        override fun observeValue(key: String): Flow<String?> = emptyFlow()

        override suspend fun upsert(entity: SettingEntity) = Unit

        override suspend fun deleteByKey(key: String) = Unit

        override suspend fun listAll(): List<SettingEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class TestBooks : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? = null

        override suspend fun getById(id: Long): WorldBookEntity? = null

        override suspend fun upsert(entity: WorldBookEntity): Long = entity.id

        override suspend fun deleteByCharacter(characterId: Long) = Unit

        override suspend fun listAll(): List<WorldBookEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class TestBindings : BindingDao {
        override suspend fun insert(entity: BindingEntity): Long = entity.id

        override suspend fun firstEnabled(
            conversationId: Long,
            kind: String,
        ): BindingEntity? = null

        override suspend fun listAll(): List<BindingEntity> = error("unused")
    }

    private class TestLedgers : LedgerDao {
        override suspend fun insert(entity: LedgerEntity): Long = entity.id

        override suspend fun latest(
            conversationId: Long,
            phase: String,
        ): LedgerEntity? = null

        override suspend fun listAll(): List<LedgerEntity> = error("unused")
    }

    private class TestMemories : MemoryDao {
        override suspend fun listByConversation(conversationId: Long): List<MemoryEntity> = emptyList()

        override suspend fun insert(entity: MemoryEntity): Long = entity.id

        override suspend fun setStatus(
            id: Long,
            status: String,
            updatedAt: Long,
        ) = Unit

        override suspend fun setStatusIf(
            id: Long,
            status: String,
            requiredStatus: String,
            updatedAt: Long,
        ): Int = 0
    }

    private companion object {
        const val CONVERSATION = 1L
        const val CHARACTER = 1L
        const val PROVIDER = 1L
        const val CLOCK = 10L
        const val FIRST = 1L
        const val SECOND = 2L
        const val THIRD = 3L
        const val API_KEY = "sk-test"
        const val PARTIAL = "半截"
        const val VIGOR_LINE = "体力 80 改为 70。"
        const val TOKEN_OPEN = "[[check:"
        const val FIRST_TOKEN = "[[check:1]]"
        const val CHOSEN = "留在店里"
        const val HTTP_UNAVAILABLE = 500
        const val HTTP_OK = 200
        const val PIPE_BYTES = 1024L
        const val UNKNOWN_LENGTH = -1L
        const val WAIT_MS = 5000L
    }
}
