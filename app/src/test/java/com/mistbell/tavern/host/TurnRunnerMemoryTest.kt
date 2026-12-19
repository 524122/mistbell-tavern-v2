package com.mistbell.tavern.host

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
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
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.EmptyPlayStore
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
import com.mistbell.tavern.data.story.StoryOptions
import kotlinx.coroutines.CancellationException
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
import okio.Buffer
import okio.Pipe
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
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

    @Test
    fun pendingCheckIsNarratedOnceAndStaysOnTheHud() =
        runTest {
            server.enqueue(sse("好。"))
            server.enqueue(sse("又好。"))
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner = TurnRunner(host(false, hooks = PlayHooks(play)), scope) { CLOCK }
                assertNull(runner.send(request(), onPartial = {}).error)
                val first = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(first)
                assertTrue(contents(first!!.body.readUtf8()).contains(VIGOR_LINE))
                assertNull(play.pendingCheck(CONVERSATION))
                // 模型没写占位符，宿主把结果句补在正文末尾。
                val narrated = runner.host.chat.listMessages(CONVERSATION).last { it.role == ASSISTANT }
                assertTrue(narrated.content.endsWith(VIGOR_LINE))
                assertEquals(VIGOR_LINE, play.latestCheck(CONVERSATION)?.changes)

                assertNull(runner.send(request(), onPartial = {}).error)
                val second = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(second)
                // 结果句已经写进上一条回复的历史里，这里要确认的是不再注入待叙述的判定。
                assertFalse(contents(second!!.body.readUtf8()).contains(TOKEN_OPEN))
                assertEquals(VIGOR_LINE, play.latestCheck(CONVERSATION)?.changes)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun failedSendKeepsTheCheckUntilATurnPersists() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(HTTP_UNAVAILABLE).setBody("down"))
            server.enqueue(sse("好。"))
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner = TurnRunner(host(false, hooks = PlayHooks(play)), scope) { CLOCK }
                assertNotNull(runner.send(request(), onPartial = {}).error)
                val first = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(first)
                assertTrue(contents(first!!.body.readUtf8()).contains(VIGOR_LINE))
                assertEquals(VIGOR_LINE, play.pendingCheck(CONVERSATION)?.changes)

                assertNull(runner.send(request(), onPartial = {}).error)
                val second = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(second)
                assertTrue(contents(second!!.body.readUtf8()).contains(VIGOR_LINE))
                assertNull(play.pendingCheck(CONVERSATION))
                assertEquals(VIGOR_LINE, play.latestCheck(CONVERSATION)?.changes)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun stoppedPartialDoesNotConsumeThePendingCheck() =
        runTest {
            server.enqueue(sse("好。"))
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner =
                    TurnRunner(
                        host(false, hooks = PlayHooks(play, openPartial = PARTIAL)),
                        scope,
                    ) { CLOCK }
                val job =
                    launch {
                        val running = coroutineContext[Job] ?: error("no job")
                        runner.send(request(), onPartial = { running.cancel() })
                    }
                job.join()
                assertTrue(job.isCancelled)
                assertEquals(VIGOR_LINE, play.pendingCheck(CONVERSATION)?.changes)
                val messages = runner.host.chat.listMessages(CONVERSATION)
                assertEquals(PARTIAL, messages.last { it.role == ASSISTANT }.content)
                assertNull(runner.send(request(), onPartial = {}).error)
                val again = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(again)
                assertTrue(contents(again!!.body.readUtf8()).contains(VIGOR_LINE))
                assertNull(play.pendingCheck(CONVERSATION))
                assertEquals(VIGOR_LINE, play.latestCheck(CONVERSATION)?.changes)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun closedPlayStillNarratesThePendingCheckOnce() =
        runTest {
            server.enqueue(sse("好。"))
            server.enqueue(sse("又好。"))
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner =
                    TurnRunner(
                        host(false, hooks = PlayHooks(play, playEnabled = false)),
                        scope,
                    ) { CLOCK }
                assertNull(runner.send(request(), onPartial = {}).error)
                val first = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(first)
                val text = contents(first!!.body.readUtf8())
                assertTrue(text.contains(VIGOR_LINE))
                assertFalse(text.contains(STORED_VIGOR))
                assertEquals(0, play.writes)
                assertNull(play.pendingCheck(CONVERSATION))
                val narrated = runner.host.chat.listMessages(CONVERSATION).last { it.role == ASSISTANT }
                assertTrue(narrated.content.endsWith(VIGOR_LINE))

                assertNull(runner.send(request(), onPartial = {}).error)
                val second = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(second)
                assertFalse(contents(second!!.body.readUtf8()).contains(TOKEN_OPEN))
                assertEquals(VIGOR_LINE, play.latestCheck(CONVERSATION)?.changes)
                assertEquals(0, play.writes)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun laterCheckIsNotClearedByTheTurnThatNarratedTheEarlierOne() =
        runTest {
            server.enqueue(sse("好。"))
            server.enqueue(sse("又好。"))
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            var added = false
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner =
                    TurnRunner(
                        host(
                            false,
                            hooks =
                                PlayHooks(play) {
                                    if (!added) {
                                        added = true
                                        play.addPending(LATER_LINE)
                                    }
                                },
                        ),
                        scope,
                    ) { CLOCK }
                assertNull(runner.send(request(), onPartial = {}).error)
                val first = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(first)
                val firstText = contents(first!!.body.readUtf8())
                assertTrue(firstText.contains(VIGOR_LINE))
                assertFalse(firstText.contains(LATER_LINE))
                assertEquals(LATER_LINE, play.pendingCheck(CONVERSATION)?.changes)

                assertNull(runner.send(request(), onPartial = {}).error)
                val second = server.takeRequest(PRESENT_WAIT_MS, TimeUnit.MILLISECONDS)
                assertNotNull(second)
                val secondText = contents(second!!.body.readUtf8())
                assertTrue(secondText.contains(LATER_LINE))
                assertFalse(secondText.contains(FIRST_TOKEN))
                assertNull(play.pendingCheck(CONVERSATION))
                assertEquals(LATER_LINE, play.latestCheck(CONVERSATION)?.changes)
            } finally {
                scope.cancel()
            }
        }

    /** 一个提供商都没配时，发送要变成一条错误，而不是把异常抛给界面把应用带崩。 */
    @Test
    fun noProviderReturnsAnErrorInsteadOfThrowing() =
        runTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val noProvider = host(false).copy(providers = ProviderRepository(FakeProviderDao(null), FakeSecrets()))
                val runner = TurnRunner(noProvider, scope) { CLOCK }
                val outcome = runner.send(request(), onPartial = {})
                assertNotNull(outcome.error)
                assertFalse(outcome.userSaved)
                assertEquals(seed().size, runner.host.chat.listMessages(CONVERSATION).size)
            } finally {
                scope.cancel()
            }
        }

    /** 回复只有一个半截占位符：清洗之后没有正文，不留空白气泡。 */
    @Test
    fun aStoppedReplyThatIsOnlyAPartialPlaceholderLeavesNoEmptyBubble() =
        runTest {
            server.enqueue(sse("[[check:1"))
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner = TurnRunner(host(false, hooks = PlayHooks(play)), scope) { CLOCK }
                val job =
                    launch {
                        val running = coroutineContext[Job] ?: error("no job")
                        runner.send(request(), onPartial = { running.cancel() })
                    }
                job.join()
                val messages = runner.host.chat.listMessages(CONVERSATION)
                assertEquals(seed().size + 1, messages.size)
                assertTrue(messages.none { it.role == ASSISTANT && it.content.isBlank() })
            } finally {
                scope.cancel()
            }
        }

    /** 首段还没到就失败：只留用户那句话，不落一条空白回复。 */
    @Test
    fun networkFailureWithoutTextDoesNotLeaveAnEmptyReply() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(HTTP_UNAVAILABLE).setBody("down"))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner = TurnRunner(host(false), scope) { CLOCK }
                val outcome = runner.send(request(), onPartial = {})
                assertNotNull(outcome.error)
                assertTrue(outcome.userSaved)
                val messages = runner.host.chat.listMessages(CONVERSATION)
                assertEquals(seed().size + 1, messages.size)
                assertTrue(messages.none { it.role == ASSISTANT && it.content.isBlank() })
            } finally {
                scope.cancel()
            }
        }

    /** 读到一半连接断掉：屏幕上已经有的半截回复要落库，不能凭空消失。 */
    @Test
    fun aDroppedStreamKeepsTheTextAlreadyOnScreen() =
        runTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner =
                    TurnRunner(
                        host(false, hooks = PlayHooks(failAfterPartial = PARTIAL)),
                        scope,
                    ) { CLOCK }
                val outcome = runner.send(request(), onPartial = {})
                assertNotNull(outcome.error)
                val messages = runner.host.chat.listMessages(CONVERSATION)
                assertEquals(PARTIAL, messages.last { it.role == ASSISTANT }.content)
            } finally {
                scope.cancel()
            }
        }

    /** 保存自己失败（库写不进去）不能把异常抛给界面：这一轮按失败收尾，用户那句话算落库了。 */
    @Test
    fun aFailingSaveDoesNotEscapeTheRunner() =
        runTest {
            server.enqueue(sse("好。"))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val hooks = PlayHooks(onMessageDao = { it.failInsertRole = ASSISTANT })
                val runner = TurnRunner(host(false, hooks = hooks), scope) { CLOCK }
                val outcome = runner.send(request(), onPartial = {})
                assertNotNull(outcome.error)
                assertTrue(outcome.userSaved)
                assertNull(outcome.trace)
                assertEquals(seed().size + 1, runner.host.chat.listMessages(CONVERSATION).size)
            } finally {
                scope.cancel()
            }
        }

    /** 溯源回读失败：这一轮已经发出去了，按「已落库」收尾，不能抛异常。 */
    @Test
    fun aFailingTraceReadDoesNotEscapeTheRunner() =
        runTest {
            server.enqueue(sse("好。"))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                // 装配读一次历史，结束时回读一次：让第二次抛异常。
                var dao: FakeMessageDao? = null
                val hooks =
                    PlayHooks(
                        onMessageDao = {
                            dao = it
                            it.failReadOnCall = 2
                        },
                    )
                val runner = TurnRunner(host(false, hooks = hooks), scope) { CLOCK }
                val outcome = runner.send(request(), onPartial = {})
                assertNotNull(outcome.error)
                assertTrue(outcome.userSaved)
                assertNull(outcome.trace)
                dao?.failReadOnCall = 0
                assertEquals(seed().size + 2, runner.host.chat.listMessages(CONVERSATION).size)
            } finally {
                scope.cancel()
            }
        }

    /** 溯源回读时取消：用户消息已经落库，取消要带上这个结果，不能变成普通取消。 */
    @Test
    fun cancellingTheTraceReadBackReportsTheUserMessageAsSaved() =
        runTest {
            server.enqueue(sse("好。"))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                var dao: FakeMessageDao? = null
                val hooks =
                    PlayHooks(
                        onMessageDao = {
                            dao = it
                            it.failReadOnCall = 2
                            it.readFailure = { CancellationException("回读被取消") }
                        },
                    )
                val runner = TurnRunner(host(false, hooks = hooks), scope) { CLOCK }
                var thrown: CancellationException? = null
                val job =
                    launch {
                        try {
                            runner.send(request(), onPartial = {})
                        } catch (error: CancellationException) {
                            thrown = error
                            throw error
                        }
                    }
                job.join()
                assertTrue(thrown is SendStopped)
                assertTrue((thrown as SendStopped).userSaved)
                dao?.failReadOnCall = 0
                val messages = runner.host.chat.listMessages(CONVERSATION)
                assertTrue(messages.any { it.role == "user" && it.content == CHOSEN })
            } finally {
                scope.cancel()
            }
        }

    /** 地址非法且密钥已填：构建请求会抛 IllegalArgumentException，要变成一条错误，不能把应用带崩。 */
    @Test
    fun anAddressOkHttpRejectsBecomesAnErrorAfterTheUserMessageIsStored() =
        runTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val hooks = PlayHooks()
                hooks.baseUrlOverride = "not a url"
                val runner = TurnRunner(host(false, hooks = hooks), scope) { CLOCK }
                val outcome = runner.send(request(), onPartial = {})
                assertNotNull(outcome.error)
                assertTrue(outcome.userSaved)
                val messages = runner.host.chat.listMessages(CONVERSATION)
                assertTrue(messages.any { it.role == "user" && it.content == CHOSEN })
            } finally {
                scope.cancel()
            }
        }

    /** 异常自己没带消息时不能报成「还没有配置模型提供商」。 */
    @Test
    fun aFailureWithoutAMessageIsNotReportedAsAMissingProvider() =
        runTest {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val hooks = PlayHooks(onMessageDao = { it.failReadOnCall = 1 })
                val runner = TurnRunner(host(false, hooks = hooks), scope) { CLOCK }
                val outcome = runner.send(request(), onPartial = {})
                assertNotNull(outcome.error)
                assertFalse(outcome.error!!.contains("提供商"))
                assertFalse(outcome.userSaved)
            } finally {
                scope.cancel()
            }
        }

    /** 半截回复只写完一条占位符：只确认这一条。结果相同的另一条留着，不能被一起确认。 */
    @Test
    fun aStoppedReplyConfirmsOnlyTheIdenticalCheckNamedByTheToken() =
        runTest {
            val play = NarratedPlayStore()
            play.addPending(VIGOR_LINE)
            play.addPending(VIGOR_LINE)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val runner =
                    TurnRunner(
                        host(false, hooks = PlayHooks(play, openPartial = PARTIAL + FIRST_TOKEN)),
                        scope,
                    ) { CLOCK }
                val job =
                    launch {
                        val running = coroutineContext[Job] ?: error("no job")
                        runner.send(request(), onPartial = { running.cancel() })
                    }
                job.join()
                assertTrue(job.isCancelled)
                val stored = runner.host.chat.listMessages(CONVERSATION).last { it.role == ASSISTANT }.content
                assertFalse(stored.contains(TOKEN_OPEN))
                assertEquals(1, Regex(Regex.escape(VIGOR_LINE)).findAll(stored).count())
                assertEquals(listOf(2L), play.pendingChecks(CONVERSATION).map { it.id })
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
        hooks: PlayHooks = PlayHooks(),
    ): TurnHost {
        val messageDao = FakeMessageDao(messages)
        hooks.onMessageDao?.invoke(messageDao)
        val conversation =
            ConversationEntity(
                id = CONVERSATION,
                characterId = CHARACTER,
                createdAt = CLOCK,
                updatedAt = CLOCK,
                activeLeafMessageId = leafId,
                memoryEnabled = memoryEnabled,
                playEnabled = hooks.playEnabled,
            )
        val provider =
            ProviderEntity(
                id = PROVIDER,
                name = "本地",
                baseUrl = hooks.baseUrlOverride ?: server.url("/v1").toString(),
                model = "test-model",
                createdAt = CLOCK,
            )
        return TurnHost(
            chat = ChatRepository(FakeConversationDao(conversation), messageDao),
            providers = ProviderRepository(FakeProviderDao(provider), FakeSecrets()),
            books = WorldBookRepository(FakeWorldBookDao(storedBook())),
            settings = SettingsRepository(FakeSettingsDao()),
            memories = MemoryRepository(FakeMemoryDao(insertedFacts)),
            bindings = BindingRepository(FakeBindingDao()),
            ledgers = LedgerRepository(FakeLedgerDao()),
            httpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        hooks.onRequest()
                        val partial = hooks.openPartial
                        val failing = hooks.failAfterPartial
                        if (failing != null && !hooks.partialOpened) {
                            hooks.partialOpened = true
                            failingAfterFirstEvent(chain.request(), failing)
                        } else if (partial != null && !hooks.partialOpened) {
                            hooks.partialOpened = true
                            openEndedPartial(chain.request(), partial)
                        } else {
                            chain.proceed(chain.request())
                        }
                    }.connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .build(),
            play = hooks.play,
        )
    }

    private class PlayHooks(
        val play: PlayStore = EmptyPlayStore,
        val openPartial: String? = null,
        val failAfterPartial: String? = null,
        val playEnabled: Boolean = play !is EmptyPlayStore,
        // onRequest 必须留在最后：已有的调用用尾随 lambda 传的就是它。
        val onMessageDao: ((FakeMessageDao) -> Unit)? = null,
        val onRequest: () -> Unit = {},
    ) {
        var partialOpened: Boolean = false
        var baseUrlOverride: String? = null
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

    /**
     * 先给一段，下一段之前抛 IO 异常：模拟读到一半连接断掉。
     */
    private fun failingAfterFirstEvent(
        request: Request,
        content: String,
    ): Response {
        val event = """{"choices":[{"delta":{"content":"$content"}}]}"""
        val first = "data: $event\n\n"
        val source =
            object : Source {
                private var sent = false

                override fun read(
                    sink: Buffer,
                    byteCount: Long,
                ): Long {
                    if (sent) throw IOException("连接断了")
                    sent = true
                    sink.writeUtf8(first)
                    return first.toByteArray().size.toLong()
                }

                override fun timeout(): Timeout = Timeout.NONE

                override fun close() = Unit
            }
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

                    override fun source() = source.buffer()
                },
            ).build()
    }

    /**
     * 只给一段、不发结束标记，读取停在下一段。
     * 假服务器的节流会连请求体一起拖住，请求还没读完就超时，测不到停止。
     */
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
        private val lock = Any()

        fun addPending(changes: String) {
            synchronized(lock) {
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
        }

        override suspend fun <T> transact(block: suspend PlayStore.() -> T): T = block()

        override suspend fun cells(conversationId: Long): List<StateCell> {
            return listOf(StateCell(BuiltInPlay.VIGOR, VIGOR))
        }

        override suspend fun latestCheck(conversationId: Long): StoredCheck? {
            return synchronized(lock) { checks.lastOrNull() }
        }

        override suspend fun pendingChecks(conversationId: Long): List<StoredCheck> {
            return synchronized(lock) { checks.filter { it.pendingPrompt } }
        }

        var writes: Int = 0

        override suspend fun saveCell(write: CellWrite) {
            writes += 1
        }

        override suspend fun saveCheck(write: CheckWrite): Long {
            writes += 1
            return 0L
        }

        override suspend fun acknowledgeNarration(
            conversationId: Long,
            checkIds: List<Long>,
            assistantMessageId: Long,
            now: Long,
        ) {
            val targets = checkIds.toSet()
            synchronized(lock) {
                for (index in checks.indices) {
                    val current = checks[index]
                    if (current.id in targets && current.pendingPrompt) {
                        checks[index] = current.copy(pendingPrompt = false)
                    }
                }
            }
        }

        private companion object {
            const val ROLL = 4
            const val MODIFIER = 8
            const val VIGOR = "70"
        }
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

        override suspend fun setPlayEnabled(
            id: Long,
            enabled: Boolean,
        ) {
            if (conversation.id == id) {
                conversation = conversation.copy(playEnabled = enabled)
            }
        }

        override suspend fun deleteById(id: Long) = error("$id")
    }

    private class FakeMessageDao(seed: List<MessageEntity>) : MessageDao {
        private val rows = seed.toMutableList()
        private var nextId = seed.maxOf { it.id } + 1
        private var reads = 0

        /** 注入故障：第几次读取抛异常，0 表示不抛。 */
        var failReadOnCall: Int = 0
        var readFailure: () -> Throwable = { IOException() }

        /** 注入故障：插入这个角色的消息时抛异常。 */
        var failInsertRole: String? = null

        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> = emptyFlow()

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> {
            reads += 1
            if (failReadOnCall == reads) throw readFailure()
            return rows.filter { it.conversationId == conversationId }
        }

        override suspend fun hasAnyMessage(conversationId: Long): Boolean {
            return rows.any { it.conversationId == conversationId }
        }

        override suspend fun insert(entity: MessageEntity): Long {
            if (entity.role == failInsertRole) error("库写不进去")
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

    private class FakeProviderDao(private val provider: ProviderEntity?) : ProviderDao {
        override fun observeAll(): Flow<List<ProviderEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ProviderEntity? = provider?.takeIf { it.id == id }

        override suspend fun getFirstEnabled(): ProviderEntity? = provider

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

        override suspend fun listAll(): List<SettingEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class FakeWorldBookDao(private val book: WorldBookEntity) : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? {
            return book.takeIf { it.characterId == characterId }
        }

        override suspend fun getById(id: Long): WorldBookEntity? = book.takeIf { it.id == id }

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
        ): BindingEntity? {
            check(conversationId != 0L || kind.isNotEmpty())
            return null
        }

        override suspend fun listAll(): List<BindingEntity> = error("unused")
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

        override suspend fun listAll(): List<LedgerEntity> = error("unused")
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

        override suspend fun setStatusIf(
            id: Long,
            status: String,
            requiredStatus: String,
            updatedAt: Long,
        ): Int = error("$id $status $requiredStatus $updatedAt")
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
        const val ASSISTANT = "assistant"
        const val PARTIAL = "半截"
        const val VIGOR_LINE = "体力 80 改为 70。"
        const val TOKEN_OPEN = "[[check:"
        const val FIRST_TOKEN = "[[check:1]]"
        const val STORED_VIGOR = "体力 70"
        const val LATER_LINE = "体力 70 改为 60。"
        const val HTTP_UNAVAILABLE = 500
        const val TIMEOUT_SECONDS = 2L
        const val HTTP_OK = 200
        const val PIPE_BYTES = 1024L
        const val UNKNOWN_LENGTH = -1L
        const val PRESENT_WAIT_MS = 5000L
        const val ABSENT_WAIT_MS = 1000L
    }
}
