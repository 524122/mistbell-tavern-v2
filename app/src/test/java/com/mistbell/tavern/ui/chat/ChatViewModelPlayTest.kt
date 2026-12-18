package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.capability.scene.ActionCopy
import com.mistbell.tavern.capability.scene.ActionOffer
import com.mistbell.tavern.capability.scene.PlaySnapshot
import com.mistbell.tavern.capability.scene.SceneState
import com.mistbell.tavern.capability.scene.SceneTransitionResult
import com.mistbell.tavern.capability.scene.SceneTransitionWrite
import com.mistbell.tavern.capability.scene.StoryDefinition
import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.interop.CharacterCard
import com.mistbell.tavern.data.local.dao.BindingDao
import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.LedgerDao
import com.mistbell.tavern.data.local.dao.MemoryDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.dao.ProviderDao
import com.mistbell.tavern.data.local.dao.SettingsDao
import com.mistbell.tavern.data.local.dao.WorldBookDao
import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.CharacterEntity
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
import com.mistbell.tavern.data.repository.BindingRepository
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.LedgerRepository
import com.mistbell.tavern.data.repository.MemoryRepository
import com.mistbell.tavern.data.repository.ProviderRepository
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.WorldBookRepository
import com.mistbell.tavern.data.secure.SecretStore
import com.mistbell.tavern.host.PlayAction
import com.mistbell.tavern.host.TurnHost
import com.mistbell.tavern.host.TurnRunner
import com.mistbell.tavern.story.RainyBookstoreStory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 结算还停在库里时再点一次，不能再开一轮检定。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelPlayTest {
    private var httpOverride: OkHttpClient? = null
    private var memoryDaoOverride: MemoryDaoStub? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        httpOverride = null
        memoryDaoOverride = null
        Dispatchers.resetMain()
    }

    @Test
    fun boundStoryShowsSceneNameAndStoryRows() =
        runTest {
            val story = RainyBookstoreStory.definition
            val scene =
                SceneState(
                    binding = story.binding(),
                    sceneId = RainyBookstoreStory.SCENE_BOOKSTORE,
                    sceneLabel = "雨夜书店",
                    keys = story.keys,
                )
            val viewModel = viewModel(ScenePlayStore(scene))
            viewModel.load(CHARACTER)

            assertEquals("雨夜书店", viewModel.state.value.sceneLabel)
            assertEquals("体力", viewModel.state.value.playRows.first().label)
        }

    @Test
    fun secondPlayWhileTheFirstSettlementIsWaitingIsDropped() =
        runTest {
            val play = GatePlayStore()
            val viewModel = viewModel(play)
            viewModel.load(CHARACTER)
            assertEquals(NAME, viewModel.state.value.characterName)

            viewModel.play(PlayAction.Probe)
            assertTrue(viewModel.state.value.settling)
            assertEquals(1, play.settlements)

            viewModel.play(PlayAction.Probe)
            assertEquals(1, play.settlements)

            play.release.complete(Unit)
            assertFalse(viewModel.state.value.settling)
            assertEquals(1, play.settlements)
            assertTrue(viewModel.state.value.checkText?.contains(BuiltInPlay.CHECK_NAME) == true)
        }

    /** 结算还没落库时点发送：请求要丢掉，草稿留在输入框里。 */
    @Test
    fun sendWhileSettlingIsDroppedAndKeepsTheDraft() =
        runTest {
            val play = GatePlayStore()
            val viewModel = viewModel(play)
            viewModel.load(CHARACTER)
            viewModel.play(PlayAction.Probe)
            assertTrue(viewModel.state.value.settling)

            viewModel.onInputChange("在吗")
            viewModel.send()
            assertEquals("在吗", viewModel.state.value.input)
            assertFalse(viewModel.state.value.sending)

            play.release.complete(Unit)
            assertFalse(viewModel.state.value.settling)
        }

    /** 一个提供商都没配：这句话没落库，要回到输入框，界面上给一条错误而不是崩。 */
    @Test
    fun sendWithoutAProviderKeepsTheDraftAndShowsTheError() =
        runTest {
            val viewModel = viewModel(GatePlayStore())
            viewModel.load(CHARACTER)
            viewModel.onInputChange("在吗")
            viewModel.send()
            assertEquals("在吗", viewModel.state.value.input)
            assertNotNull(viewModel.state.value.error)
            assertFalse(viewModel.state.value.sending)
        }

    /**
     * 结果句已经出现在半截回复里再点停止：宿主会确认这次判定。
     * 取消不能把界面留在「下一次回复会补上」。
     */
    @Test
    fun stopAfterTheResultSentenceClearsThePendingPrompt() =
        runTest {
            val sentence = SkillCheck.prose(PENDING)
            val play = AcknowledgingPlayStore(PENDING)
            httpOverride =
                OkHttpClient.Builder().addInterceptor { chain ->
                    hangingAfter(chain.request(), sentence)
                }.build()
            val viewModel = viewModel(play, baseUrl = "http://127.0.0.1:9/v1")
            viewModel.load(CHARACTER)
            assertTrue(viewModel.state.value.checkPending)

            viewModel.onInputChange("在吗")
            viewModel.send()
            val streamed = System.currentTimeMillis() + WAIT_MILLIS
            while (
                !viewModel.state.value.streamingText.contains(sentence) &&
                System.currentTimeMillis() < streamed
            ) {
                Thread.sleep(PAUSE_MILLIS)
            }
            assertTrue(viewModel.state.value.streamingText.contains(sentence))

            viewModel.stop()
            val stopped = System.currentTimeMillis() + WAIT_MILLIS
            while (viewModel.state.value.sending && System.currentTimeMillis() < stopped) {
                Thread.sleep(PAUSE_MILLIS)
            }

            assertFalse(viewModel.state.value.sending)
            assertFalse(viewModel.state.value.checkPending)
            assertFalse(viewModel.state.value.checkText.orEmpty().contains("还没讲"))
            assertEquals(false, play.latestCheck(CONVERSATION)?.pendingPrompt)
        }

    /** 停止之后刷新读库失败：仍是原来的取消，不能换成读库异常穿出去。 */
    @Test
    fun stopStillCancelsWhenRefreshingMemoriesFails() =
        runTest {
            val escaped = mutableListOf<Throwable>()
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { _, error -> escaped += error }
            try {
                val gate = CompletableDeferred<Unit>()
                memoryDaoOverride = MemoryDaoStub(failOnCall = MEMORY_REFRESH_AFTER_LOAD)
                val viewModel = viewModel(GatePlayStore(), gate)
                viewModel.load(CHARACTER)
                viewModel.onInputChange("在吗")
                viewModel.send()
                assertTrue(viewModel.state.value.sending)

                viewModel.stop()

                assertFalse(viewModel.state.value.sending)
                assertEquals("在吗", viewModel.state.value.input)
                assertEquals(null, viewModel.state.value.error)
                assertTrue(escaped.none { it !is CancellationException })
            } finally {
                Thread.setDefaultUncaughtExceptionHandler(previous)
            }
        }

    /** 提供商还没选出来就点停止：用户消息没落库，原话要回到输入框。 */
    @Test
    fun stopBeforeTheUserMessageIsStoredRestoresTheDraft() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val viewModel = viewModel(GatePlayStore(), gate)
            viewModel.load(CHARACTER)
            viewModel.onInputChange("在吗")
            viewModel.send()
            assertTrue(viewModel.state.value.sending)
            assertEquals("", viewModel.state.value.input)

            viewModel.stop()

            assertFalse(viewModel.state.value.sending)
            assertEquals("在吗", viewModel.state.value.input)
        }

    /** 停止之前又写了新草稿：还回去的不能是已经清掉的那句。 */
    @Test
    fun stopBeforeSaveKeepsADraftTypedWhileSending() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val viewModel = viewModel(GatePlayStore(), gate)
            viewModel.load(CHARACTER)
            viewModel.onInputChange("在吗")
            viewModel.send()
            viewModel.onInputChange("算了，换一句")

            viewModel.stop()

            assertFalse(viewModel.state.value.sending)
            assertEquals("算了，换一句", viewModel.state.value.input)
        }

    /** 用户消息已经落库后再停止：输入框保持清空，避免同一句再发一次。 */
    @Test
    fun stopAfterTheUserMessageIsStoredLeavesTheDraftCleared() =
        runTest {
            val hang = CompletableDeferred<Unit>()
            val viewModel = viewModel(GatePlayStore(), hangSend = hang)
            viewModel.load(CHARACTER)
            viewModel.onInputChange("在吗")
            viewModel.send()
            assertTrue(viewModel.state.value.sending)
            assertEquals("", viewModel.state.value.input)

            viewModel.stop()
            hang.complete(Unit)

            assertFalse(viewModel.state.value.sending)
            assertEquals("", viewModel.state.value.input)
        }

    /**
     * 溯源回读抛出取消：用户消息已经落库，输入框不能把这句填回来。
     * 打开会话读一次，装配再读一次，第三次才是回读。
     */
    @Test
    fun stopDuringTraceReadBackLeavesTheDraftCleared() =
        runTest {
            val server = MockWebServer()
            server.start()
            try {
                server.enqueue(traceReply("好。"))
                val messages = MessageDaoStub(cancelOnRead = TRACE_READ)
                val viewModel =
                    viewModel(
                        GatePlayStore(),
                        messages = messages,
                        baseUrl = server.url("/v1").toString(),
                    )
                viewModel.load(CHARACTER)
                viewModel.onInputChange("在吗")
                viewModel.send()
                val deadline = System.currentTimeMillis() + WAIT_MILLIS
                while (viewModel.state.value.sending && System.currentTimeMillis() < deadline) {
                    Thread.sleep(PAUSE_MILLIS)
                }

                assertFalse(viewModel.state.value.sending)
                assertEquals("", viewModel.state.value.input)
                assertTrue(messages.stored().any { it.content == "在吗" })
            } finally {
                server.shutdown()
            }
        }

    /** 发送还在等的时候又改了草稿：失败回填不能把用户新写的内容盖掉。 */
    @Test
    fun aDraftTypedWhileSendingSurvivesTheFailure() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val viewModel = viewModel(GatePlayStore(), gate)
            viewModel.load(CHARACTER)
            viewModel.onInputChange("在吗")
            viewModel.send()
            assertTrue(viewModel.state.value.sending)

            viewModel.onInputChange("算了，换一句")
            gate.complete(Unit)
            assertFalse(viewModel.state.value.sending)
            assertNotNull(viewModel.state.value.error)
            assertEquals("算了，换一句", viewModel.state.value.input)
        }

    /** 玩法存储抛出运行时异常：要变成一条错误，不能把应用带崩。 */
    @Test
    fun aRuntimeFailureInThePlayStoreBecomesAnError() =
        runTest {
            val viewModel = viewModel(ThrowingPlayStore())
            viewModel.load(CHARACTER)

            viewModel.play(PlayAction.Probe)

            assertFalse(viewModel.state.value.settling)
            assertNotNull(viewModel.state.value.error)
        }

    @Test
    fun boundStoryOffersActionsWhileAnOrdinaryConversationHasNone() =
        runTest {
            val story = RainyBookstoreStory.definition
            val scene =
                SceneState(
                    binding = story.binding(),
                    sceneId = RainyBookstoreStory.SCENE_BOOKSTORE,
                    sceneLabel = "雨夜书店",
                    keys = story.keys,
                )
            val snapshot =
                PlaySnapshot(
                    scene = scene,
                    definition = story,
                    activeLeafId = 7L,
                    revision = 2L,
                )
            val bound = viewModel(ScenePlayStore(scene, snapshot))
            bound.load(CHARACTER)

            assertEquals(
                listOf(RainyBookstoreStory.ACTION_LOOK_LEDGER, RainyBookstoreStory.ACTION_ENTER_FOREST),
                bound.state.value.actionOffers.map { it.actionId },
            )
            val offer = bound.state.value.actionOffers.first()
            assertEquals("翻看旧账本", offer.label)
            assertEquals(7L, offer.token.leafMessageId)
            assertEquals(2L, offer.token.revision)

            val ordinary = viewModel(GatePlayStore())
            ordinary.load(CHARACTER)
            assertTrue(ordinary.state.value.actionOffers.isEmpty())
            assertTrue(ordinary.state.value.sceneLabel == null)
        }

    @Test
    fun actingOnceSettlesAndKeepsTheDraftWhileTheStoreIsBusy() =
        runTest {
            val story = RainyBookstoreStory.definition
            val gate = CompletableDeferred<Unit>()
            val play = StoryPlayStore(story, gate)
            val messages = MessageDaoStub()
            val viewModel = viewModel(play, messages = messages)
            viewModel.load(CHARACTER)
            val offer = viewModel.state.value.actionOffers.first()
            assertEquals(RainyBookstoreStory.ACTION_LOOK_LEDGER, offer.actionId)

            viewModel.onInputChange("我来躲雨")
            viewModel.act(offer)
            assertTrue(viewModel.state.value.settling)
            assertEquals(1, play.settlements)
            assertEquals("我来躲雨", viewModel.state.value.input)
            viewModel.act(offer)
            assertEquals(1, play.settlements)
            viewModel.onInputChange("再看看")
            assertEquals("再看看", viewModel.state.value.input)

            gate.complete(Unit)

            assertFalse(viewModel.state.value.settling)
            assertFalse(viewModel.state.value.sending)
            assertEquals("再看看", viewModel.state.value.input)
            assertEquals("true", play.written.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }.value)
            assertEquals(
                listOf(RainyBookstoreStory.ACTION_ENTER_FOREST),
                viewModel.state.value.actionOffers.map { it.actionId },
            )
            assertTrue(messages.stored().any { it.role == "user" && it.content == "翻看旧账本" })
            assertEquals(1, messages.stored().count { it.role == "user" && it.content == "翻看旧账本" })
            assertEquals(ActionCopy.RESULT_KEPT, viewModel.state.value.playNotice)
            assertNotNull(viewModel.state.value.error)
        }

    @Test
    fun staleAndHiddenActionsOnlyAskForARefresh() =
        runTest {
            val story = RainyBookstoreStory.definition
            val play = StoryPlayStore(story)
            val messages = MessageDaoStub()
            val viewModel = viewModel(play, messages = messages)
            viewModel.load(CHARACTER)
            val current = viewModel.state.value.actionOffers.first()

            viewModel.act(current.copy(token = current.token.copy(revision = current.token.revision + 1)))
            assertFalse(viewModel.state.value.settling)
            assertEquals(ActionCopy.STALE, viewModel.state.value.playNotice)
            assertTrue(viewModel.state.value.error == null)
            assertEquals(1, play.settlements)
            assertTrue(messages.stored().isEmpty())
            assertTrue(play.written.isEmpty())

            val hidden =
                StoryPlayStore(
                    story,
                    initialCells = listOf(StateCell(RainyBookstoreStory.KEY_CLUE_BELL, "true")),
                )
            val guarded = viewModel(hidden, messages = messages)
            guarded.load(CHARACTER)
            val token = guarded.state.value.actionOffers.first().token
            guarded.act(ActionOffer(RainyBookstoreStory.ACTION_LOOK_LEDGER, "翻看旧账本", null, token))
            assertFalse(guarded.state.value.settling)
            assertEquals(ActionCopy.STALE, guarded.state.value.playNotice)
            assertFalse(guarded.state.value.playNotice.orEmpty().contains("钟声"))
            assertFalse(guarded.state.value.playNotice.orEmpty().contains("线索"))
            assertTrue(messages.stored().isEmpty())
            assertTrue(hidden.written.none { it.path == RainyBookstoreStory.KEY_CLUE_BELL && it.value == "false" })
        }

    private fun traceReply(content: String): MockResponse {
        val event = """{"choices":[{"delta":{"content":"$content"}}]}"""
        return MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody("data: $event\n\ndata: [DONE]\n\n")
    }

    /**
     * providerGate 卡在选提供商这一步：这轮还在等的时候，界面上的草稿可以被改。
     * baseUrl 给一轮能正常结束的本地假服务，用来停在随后的溯源回读上。
     */
    private fun viewModel(
        play: PlayStore,
        providerGate: CompletableDeferred<Unit>? = null,
        hangSend: CompletableDeferred<Unit>? = null,
        messages: MessageDaoStub = MessageDaoStub(),
        baseUrl: String? = null,
    ): ChatViewModel {
        val conversation =
            ConversationEntity(
                id = CONVERSATION,
                characterId = CHARACTER,
                title = "夜谈",
                createdAt = NOW,
                updatedAt = NOW,
            )
        val endpoint = baseUrl ?: hangSend?.let { "http://127.0.0.1:9/v1" }
        val provider =
            endpoint?.let { url ->
                ProviderEntity(
                    id = PROVIDER,
                    name = "本地",
                    baseUrl = url,
                    model = "test-model",
                    createdAt = NOW,
                )
            }
        val client =
            httpOverride
                ?: if (hangSend == null) {
                    OkHttpClient()
                } else {
                    OkHttpClient.Builder().addInterceptor { chain ->
                        runBlocking { hangSend.await() }
                        chain.proceed(chain.request())
                    }.build()
                }
        val secrets = SecretStub(provider?.let { API_KEY })
        val host =
            TurnHost(
                chat = ChatRepository(ConversationDaoStub(conversation), messages),
                providers = ProviderRepository(ProviderDaoStub(providerGate, provider), secrets),
                books = WorldBookRepository(WorldBookDaoStub()),
                settings = SettingsRepository(SettingsDaoStub()),
                memories = MemoryRepository(memoryDaoOverride ?: MemoryDaoStub()),
                bindings = BindingRepository(BindingDaoStub()),
                ledgers = LedgerRepository(LedgerDaoStub()),
                httpClient = client,
                play = play,
            )
        val character =
            CharacterEntity(
                id = CHARACTER,
                name = NAME,
                cardJson = CardJson.canonical(CharacterCard(name = NAME)),
                createdAt = NOW,
                updatedAt = NOW,
            )
        return ChatViewModel(CharacterRepository(CharacterDaoStub(character)), TurnRunner(host))
    }

    private class GatePlayStore : PlayStore {
        var settlements = 0
        val release = CompletableDeferred<Unit>()
        private val saved = mutableListOf<StateCell>()
        private var check: StoredCheck? = null

        override suspend fun <T> transact(block: suspend PlayStore.() -> T): T {
            settlements += 1
            release.await()
            return block()
        }

        override suspend fun cells(conversationId: Long): List<StateCell> = saved.toList()

        override suspend fun latestCheck(conversationId: Long): StoredCheck? = check

        override suspend fun pendingChecks(conversationId: Long): List<StoredCheck> {
            return listOfNotNull(check?.takeIf { it.pendingPrompt })
        }

        override suspend fun saveCell(write: CellWrite) {
            saved.removeAll { it.path == write.cell.path }
            saved += write.cell
        }

        override suspend fun saveCheck(write: CheckWrite): Long {
            check = write.check.copy(id = CHECK_ID, pendingPrompt = true)
            return CHECK_ID
        }

        override suspend fun acknowledgeNarration(
            conversationId: Long,
            checkIds: List<Long>,
            assistantMessageId: Long,
            now: Long,
        ) = Unit
    }

    /** 开局就有一次待叙述判定。确认之后 pending 落下，不再对界面说还没讲。 */
    private class AcknowledgingPlayStore(
        initial: StoredCheck,
    ) : PlayStore {
        private var check: StoredCheck? = initial

        override suspend fun <T> transact(block: suspend PlayStore.() -> T): T = block()

        override suspend fun cells(conversationId: Long): List<StateCell> = emptyList()

        override suspend fun latestCheck(conversationId: Long): StoredCheck? = check

        override suspend fun pendingChecks(conversationId: Long): List<StoredCheck> {
            return listOfNotNull(check?.takeIf { it.pendingPrompt })
        }

        override suspend fun saveCell(write: CellWrite) = Unit

        override suspend fun saveCheck(write: CheckWrite): Long = 0L

        override suspend fun acknowledgeNarration(
            conversationId: Long,
            checkIds: List<Long>,
            assistantMessageId: Long,
            now: Long,
        ) {
            val current = check
            if (current != null && current.id in checkIds) check = current.copy(pendingPrompt = false)
        }
    }

    /** 存储不支持这个动作：抛一个不是数据库异常的错误。 */
    private class ThrowingPlayStore : PlayStore {
        override suspend fun <T> transact(block: suspend PlayStore.() -> T): T {
            throw UnsupportedOperationException("这个存储不支持结算")
        }

        override suspend fun cells(conversationId: Long): List<StateCell> = emptyList()

        override suspend fun latestCheck(conversationId: Long): StoredCheck? = null

        override suspend fun pendingChecks(conversationId: Long): List<StoredCheck> = emptyList()

        override suspend fun saveCell(write: CellWrite) = Unit

        override suspend fun saveCheck(write: CheckWrite): Long = 0L

        override suspend fun acknowledgeNarration(
            conversationId: Long,
            checkIds: List<Long>,
            assistantMessageId: Long,
            now: Long,
        ) = Unit
    }

    private class ScenePlayStore(
        private val scene: SceneState,
        private val snapshot: PlaySnapshot = PlaySnapshot(scene = scene),
    ) : PlayStore {
        override suspend fun <T> transact(block: suspend PlayStore.() -> T): T = block()

        override suspend fun cells(conversationId: Long): List<StateCell> = emptyList()

        override suspend fun latestCheck(conversationId: Long): StoredCheck? = null

        override suspend fun pendingChecks(conversationId: Long): List<StoredCheck> = emptyList()

        override suspend fun saveCell(write: CellWrite) = Unit

        override suspend fun saveCheck(write: CheckWrite): Long = 0L

        override suspend fun acknowledgeNarration(
            conversationId: Long,
            checkIds: List<Long>,
            assistantMessageId: Long,
            now: Long,
        ) = Unit

        override suspend fun read(conversationId: Long): PlaySnapshot = snapshot
    }

    private class StoryPlayStore(
        private val story: StoryDefinition,
        private val gate: CompletableDeferred<Unit>? = null,
        initialCells: List<StateCell> = emptyList(),
    ) : PlayStore {
        var settlements = 0
        private val cells = initialCells.toMutableList()
        private val checks = mutableListOf<StoredCheck>()
        private var nextCheckId = 1L
        private var revision = 0L
        private var leaf: Long? = null
        private var sceneId = story.initialScene
        val written: List<StateCell> get() = cells.toList()

        override suspend fun <T> transact(block: suspend PlayStore.() -> T): T {
            settlements += 1
            gate?.await()
            return block()
        }

        override suspend fun cells(conversationId: Long): List<StateCell> = cells.toList()

        override suspend fun latestCheck(conversationId: Long): StoredCheck? = checks.lastOrNull()

        override suspend fun pendingChecks(conversationId: Long): List<StoredCheck> = checks.filter { it.pendingPrompt }

        override suspend fun read(conversationId: Long): PlaySnapshot =
            PlaySnapshot(
                scene =
                    SceneState(
                        binding = story.binding(),
                        sceneId = sceneId,
                        sceneLabel = story.scene(sceneId)?.label,
                        keys = story.keys,
                    ),
                cells = cells.toList(),
                latestCheck = checks.lastOrNull(),
                pendingChecks = checks.filter { it.pendingPrompt },
                definition = story,
                activeLeafId = leaf,
                revision = revision,
            )

        override suspend fun saveCell(write: CellWrite) {
            cells.removeAll { it.path == write.cell.path }
            cells += write.cell
            revision += 1
            leaf = write.anchorMessageId ?: leaf
        }

        override suspend fun saveCheck(write: CheckWrite): Long {
            val id = nextCheckId
            nextCheckId += 1
            checks += write.check.copy(id = id, pendingPrompt = true)
            revision += 1
            leaf = write.anchorMessageId ?: leaf
            return id
        }

        override suspend fun acknowledgeNarration(
            conversationId: Long,
            checkIds: List<Long>,
            assistantMessageId: Long,
            now: Long,
        ) {
            val targets = checkIds.toSet()
            checks.replaceAll { if (it.id in targets) it.copy(pendingPrompt = false) else it }
        }

        override suspend fun transition(write: SceneTransitionWrite): SceneTransitionResult {
            val target = story.scene(write.toScene)
            val wrongFrom = write.expectedFrom != null && write.expectedFrom != sceneId
            return when {
                target == null -> SceneTransitionResult.Rejected("未定义")
                wrongFrom -> SceneTransitionResult.Rejected("起点不对")
                else -> {
                    val from = sceneId
                    sceneId = write.toScene
                    revision += 1
                    leaf = write.anchorMessageId ?: leaf
                    SceneTransitionResult.Applied(from, target.id)
                }
            }
        }
    }

    private class CharacterDaoStub(
        private val character: CharacterEntity,
    ) : CharacterDao {
        override fun observeAll(): Flow<List<CharacterEntity>> = emptyFlow()

        override suspend fun getById(id: Long): CharacterEntity? = character.takeIf { it.id == id }

        override suspend fun findByName(name: String): CharacterEntity? = null

        override suspend fun listWithoutPortrait(): List<CharacterEntity> = emptyList()

        override suspend fun listPortraitKeys(): List<String> = emptyList()

        override suspend fun assignPortraitKey(
            id: Long,
            key: String,
        ): Int = 0

        override suspend fun updateCard(
            id: Long,
            name: String,
            cardJson: String,
            updatedAt: Long,
        ): Int = 0

        override suspend fun upsert(entity: CharacterEntity): Long = entity.id

        override suspend fun deleteById(id: Long) = Unit

        override suspend fun count(): Int = 1
    }

    private class ConversationDaoStub(
        private val conversation: ConversationEntity,
    ) : ConversationDao {
        override fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>> {
            return flowOf(listOf(conversation).filter { it.characterId == characterId })
        }

        override suspend fun getById(id: Long): ConversationEntity? = conversation.takeIf { it.id == id }

        override suspend fun upsert(entity: ConversationEntity): Long = entity.id

        override suspend fun touch(
            id: Long,
            updatedAt: Long,
        ) = Unit

        override suspend fun setLeaf(
            id: Long,
            leafId: Long,
            updatedAt: Long,
        ) = Unit

        override suspend fun setPlayEnabled(
            id: Long,
            enabled: Boolean,
        ) = Unit

        override suspend fun deleteById(id: Long) = Unit
    }

    private class MessageDaoStub(
        private val cancelOnRead: Int = 0,
    ) : MessageDao {
        private var nextId = 1L
        private var reads = 0
        private val rows = mutableListOf<MessageEntity>()

        fun stored(): List<MessageEntity> = rows.toList()

        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> = flowOf(emptyList())

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> {
            reads += 1
            if (cancelOnRead == reads) throw CancellationException("回读被取消")
            return rows.toList()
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
        ) = Unit

        override suspend fun deleteById(id: Long) = Unit

        override suspend fun updateParent(
            id: Long,
            parentId: Long?,
        ) = error("unused")
    }

    private class ProviderDaoStub(
        private val gate: CompletableDeferred<Unit>? = null,
        private val provider: ProviderEntity? = null,
    ) : ProviderDao {
        override fun observeAll(): Flow<List<ProviderEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ProviderEntity? = provider?.takeIf { it.id == id }

        override suspend fun getFirstEnabled(): ProviderEntity? {
            // 卡在这里等闸门：这一轮还没开始，界面上的草稿可以随便改。
            gate?.await()
            return provider
        }

        override suspend fun upsert(entity: ProviderEntity): Long = entity.id

        override suspend fun deleteById(id: Long) = Unit
    }

    private class SecretStub(
        private val apiKey: String? = null,
    ) : SecretStore {
        override fun put(
            key: String,
            value: String,
        ) = Unit

        override fun get(key: String): String? = apiKey

        override fun delete(key: String) = Unit
    }

    private class SettingsDaoStub : SettingsDao {
        override suspend fun getValue(key: String): String? = null

        override fun observeValue(key: String): Flow<String?> = emptyFlow()

        override suspend fun upsert(entity: SettingEntity) = Unit

        override suspend fun deleteByKey(key: String) = Unit

        override suspend fun listAll(): List<SettingEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class WorldBookDaoStub : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? = null

        override suspend fun getById(id: Long): WorldBookEntity? = null

        override suspend fun upsert(entity: WorldBookEntity): Long = entity.id

        override suspend fun deleteByCharacter(characterId: Long) = Unit

        override suspend fun listAll(): List<WorldBookEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class BindingDaoStub : BindingDao {
        override suspend fun insert(entity: BindingEntity): Long = entity.id

        override suspend fun firstEnabled(
            conversationId: Long,
            kind: String,
        ): BindingEntity? = null

        override suspend fun listAll(): List<BindingEntity> = error("unused")
    }

    private class LedgerDaoStub : LedgerDao {
        override suspend fun insert(entity: LedgerEntity): Long = entity.id

        override suspend fun latest(
            conversationId: Long,
            phase: String,
        ): LedgerEntity? = null

        override suspend fun listAll(): List<LedgerEntity> = error("unused")
    }

    private class MemoryDaoStub(
        private val failOnCall: Int = 0,
    ) : MemoryDao {
        private var reads = 0

        override suspend fun listByConversation(conversationId: Long): List<MemoryEntity> {
            reads += 1
            if (failOnCall == reads) error("读记忆失败")
            return emptyList()
        }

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
        const val CHARACTER = 1L
        const val CONVERSATION = 4L
        const val PROVIDER = 2L
        const val NOW = 1L
        const val API_KEY = "sk-test"
        const val CHECK_ID = 1L
        const val NAME = "店员"
        val PENDING =
            StoredCheck(
                roll = 4,
                difficulty = BuiltInPlay.DIFFICULTY,
                modifier = 8,
                success = true,
                changes = "",
                id = CHECK_ID,
                pendingPrompt = true,
            )

        /** 先吐出结果句，然后停住，让测试在结束标记之前点停止。 */
        fun hangingAfter(
            request: Request,
            content: String,
        ): Response {
            val pipe = Pipe(PIPE_BYTES)
            val sink = pipe.sink.buffer()
            val event = """{"choices":[{"delta":{"content":"$content"}}]}"""
            sink.writeUtf8("data: $event\n\n")
            sink.flush()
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

                        override fun source() = pipe.source.buffer()
                    },
                ).build()
        }

        const val PIPE_BYTES = 1024L
        const val HTTP_OK = 200
        const val UNKNOWN_LENGTH = -1L

        /** 打开会话读一次记忆，停止后再刷新是第二次。 */
        const val MEMORY_REFRESH_AFTER_LOAD = 2

        /** 打开会话读一次，装配再读一次，第三次才是发完之后的溯源回读。 */
        const val TRACE_READ = 3
        const val WAIT_MILLIS = 5_000L
        const val PAUSE_MILLIS = 20L
    }
}
