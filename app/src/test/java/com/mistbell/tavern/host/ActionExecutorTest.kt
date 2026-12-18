package com.mistbell.tavern.host

import com.mistbell.tavern.capability.StateWriter
import com.mistbell.tavern.capability.scene.ActionDecision
import com.mistbell.tavern.capability.scene.ActionOffer
import com.mistbell.tavern.capability.scene.ActionResolver
import com.mistbell.tavern.capability.scene.OfferToken
import com.mistbell.tavern.capability.scene.SceneTransitionResult
import com.mistbell.tavern.capability.scene.SceneTransitionWrite
import com.mistbell.tavern.capability.scene.StateChange
import com.mistbell.tavern.capability.scene.StoryCatalog
import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.play.PlayStore
import com.mistbell.tavern.data.repository.ChatPlayPaths
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.ImmediateTransactions
import com.mistbell.tavern.data.repository.PlayRepository
import com.mistbell.tavern.data.repository.RoomActionRecorder
import com.mistbell.tavern.story.BuiltInStories
import com.mistbell.tavern.story.RainyBookstoreStory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 规则行动在一个事务里完成校验、落库与记录；过期令牌与不可用行动零副作用。 */
class ActionExecutorTest {
    private val story = RainyBookstoreStory.definition

    @Test
    fun lookLedgerRevealsTheClueAndWritesARuleCell() =
        runTest {
            val store = store()
            val offer = offer(store, RainyBookstoreStory.ACTION_LOOK_LEDGER)

            val outcome =
                store.executor.execute(
                    ActionRequest(CONVERSATION, offer.actionId, offer.token),
                )
            val applied = outcome as ActionExecution.Applied
            val result = applied.result

            assertEquals(RainyBookstoreStory.ACTION_LOOK_LEDGER, result.actionId)
            assertEquals(RainyBookstoreStory.SCENE_BOOKSTORE, result.sceneBefore)
            assertEquals(RainyBookstoreStory.SCENE_BOOKSTORE, result.sceneAfter)
            assertNull(result.check)
            assertNull(result.sentence)
            assertEquals(
                listOf(
                    StateChange(
                        RainyBookstoreStory.KEY_CLUE_BELL,
                        "false",
                        "true",
                        StateWriter.RULE,
                    ),
                ),
                result.changes,
            )
            assertEquals(listOf(RainyBookstoreStory.KEY_CLUE_BELL), result.reveals)
            assertEquals(1L, applied.actionMessageId)

            val message = store.messages.listByConversation(CONVERSATION).single()
            assertEquals("user", message.role)
            assertEquals("翻看旧账本", message.content)
            assertEquals(1L, store.conversations.leaf(CONVERSATION))
            assertEquals(
                "true",
                store.repo.cells(CONVERSATION).first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }.value,
            )
            assertEquals(
                listOf(RainyBookstoreStory.ACTION_ENTER_FOREST),
                ActionResolver.offers(store.repo.read(CONVERSATION)).map { it.actionId },
            )
            val record = store.play.entries(CONVERSATION).single { it.kind == "action" }
            assertEquals(RainyBookstoreStory.ACTION_LOOK_LEDGER, record.path)
            assertEquals("翻看旧账本", record.reason)
            assertEquals(1L, record.anchorMessageId)
            assertEquals(1L, record.turnId)
            assertTrue(record.valueText.isEmpty())
        }

    @Test
    fun enterForestMovesTheSceneAndOffersTheForestActions() =
        runTest {
            val store = store()
            val offer = offer(store, RainyBookstoreStory.ACTION_ENTER_FOREST)

            val applied =
                store.executor.execute(ActionRequest(CONVERSATION, offer.actionId, offer.token))
                    as ActionExecution.Applied

            assertEquals(RainyBookstoreStory.SCENE_BOOKSTORE, applied.result.sceneBefore)
            assertEquals(RainyBookstoreStory.SCENE_FOREST, applied.result.sceneAfter)
            assertTrue(applied.result.changes.isEmpty())
            assertNull(applied.result.check)
            assertEquals(
                RainyBookstoreStory.SCENE_FOREST,
                store.repo.read(CONVERSATION).scene.sceneId,
            )
            assertEquals(
                listOf(
                    RainyBookstoreStory.ACTION_READ_TRACKS,
                    RainyBookstoreStory.ACTION_FOLLOW_TRACKS,
                    RainyBookstoreStory.ACTION_FOLLOW_STREAM,
                    RainyBookstoreStory.ACTION_RETURN_BOOKSTORE,
                ),
                ActionResolver.offers(store.repo.read(CONVERSATION)).map { it.actionId },
            )
            assertEquals("进入森林", store.messages.listByConversation(CONVERSATION).single().content)
        }

    @Test
    fun failedCheckSpendsVigorAndHidesTheTracksAction() =
        runTest {
            val store = forestStore()
            val offer = offer(store, RainyBookstoreStory.ACTION_READ_TRACKS)

            val applied =
                store.executor.execute(ActionRequest(CONVERSATION, offer.actionId, offer.token))
                    as ActionExecution.Applied
            val result = applied.result
            val check = result.check

            assertTrue(check != null)
            assertFalse(check!!.success)
            assertEquals(1, check.roll)
            assertEquals(8, check.modifier)
            assertEquals(RainyBookstoreStory.CHECK_DIFFICULTY, check.difficulty)
            assertEquals("辨认足迹", check.name)
            assertTrue(check.pendingPrompt)
            assertTrue(check.id > 0L)
            assertEquals(
                listOf(
                    StateChange(RainyBookstoreStory.KEY_VIGOR, "80", "75", StateWriter.RULE),
                    StateChange(RainyBookstoreStory.KEY_TRACKS_VISIBLE, "true", "false", StateWriter.RULE),
                ),
                result.changes,
            )
            assertTrue(result.reveals.isEmpty())
            assertEquals(
                "辨认足迹：掷出 1，调整 +8，难度 12，失败。体力 80 改为 75。足迹 有 改为 没有。",
                result.sentence,
            )
            assertEquals(1L, applied.actionMessageId)

            val cells = store.repo.cells(CONVERSATION)
            assertEquals("75", cells.first { it.path == RainyBookstoreStory.KEY_VIGOR }.value)
            assertEquals("false", cells.first { it.path == RainyBookstoreStory.KEY_TRACKS_VISIBLE }.value)
            val snapshot = store.repo.read(CONVERSATION)
            assertEquals(1, snapshot.pendingChecks.size)
            assertEquals(check.id, snapshot.pendingChecks.single().id)
            assertEquals(
                listOf(
                    RainyBookstoreStory.ACTION_READ_TRACKS,
                    RainyBookstoreStory.ACTION_FOLLOW_STREAM,
                    RainyBookstoreStory.ACTION_RETURN_BOOKSTORE,
                ),
                ActionResolver.offers(snapshot).map { it.actionId },
            )
            val record = store.play.entries(CONVERSATION).single { it.kind == "action" }
            assertEquals("辨认足迹", record.reason)
            assertEquals(result.sentence, record.valueText)
        }

    @Test
    fun successfulCheckKeepsVigorAndUnlocksTracks() =
        runTest {
            val store = forestStore()
            store.chat.appendMessage(
                conversationId = CONVERSATION,
                role = MessageRole.USER,
                content = "先歇口气",
                createdAt = NOW,
            )
            val offer = offer(store, RainyBookstoreStory.ACTION_READ_TRACKS)

            val applied =
                store.executor.execute(ActionRequest(CONVERSATION, offer.actionId, offer.token))
                    as ActionExecution.Applied
            val check = applied.result.check

            assertTrue(check != null)
            assertTrue(check!!.success)
            assertEquals(20, check.roll)
            assertTrue(applied.result.changes.isEmpty())
            assertEquals(listOf(RainyBookstoreStory.KEY_TRACKS_VISIBLE), applied.result.reveals)
            assertEquals("辨认足迹：掷出 20，调整 +8，难度 12，成功。", applied.result.sentence)
            assertTrue(store.repo.cells(CONVERSATION).isEmpty())
            assertEquals(
                listOf(
                    RainyBookstoreStory.ACTION_READ_TRACKS,
                    RainyBookstoreStory.ACTION_FOLLOW_TRACKS,
                    RainyBookstoreStory.ACTION_FOLLOW_STREAM,
                    RainyBookstoreStory.ACTION_RETURN_BOOKSTORE,
                ),
                ActionResolver.offers(store.repo.read(CONVERSATION)).map { it.actionId },
            )
        }

    @Test
    fun theSameTokenCannotSettleTwice() =
        runTest {
            val store = forestStore()
            val offer = offer(store, RainyBookstoreStory.ACTION_READ_TRACKS)
            val request = ActionRequest(CONVERSATION, offer.actionId, offer.token)
            assertTrue(store.executor.execute(request) is ActionExecution.Applied)
            val messages = store.messages.listByConversation(CONVERSATION).size
            val rows = store.play.count()

            val again = store.executor.execute(request)

            assertEquals(ActionExecution.Rejected(ActionResolver.STALE), again)
            assertEquals(messages, store.messages.listByConversation(CONVERSATION).size)
            assertEquals(rows, store.play.count())
            assertEquals(
                "75",
                store.repo.cells(CONVERSATION).first { it.path == RainyBookstoreStory.KEY_VIGOR }.value,
            )
        }

    @Test
    fun switchingBranchesHidesAndRestoresStateWithoutLeaking() =
        runTest {
            val store = store()
            val greeting =
                store.chat.appendMessage(
                    conversationId = CONVERSATION,
                    role = MessageRole.ASSISTANT,
                    content = "林岚抬头。",
                    createdAt = NOW,
                )
            val offer = offer(store, RainyBookstoreStory.ACTION_LOOK_LEDGER)
            val applied =
                store.executor.execute(ActionRequest(CONVERSATION, offer.actionId, offer.token))
                    as ActionExecution.Applied
            val settlement = applied.actionMessageId
            assertEquals(settlement, greeting + 1)
            assertEquals(
                ActionExecution.Rejected(ActionResolver.STALE),
                store.executor.execute(ActionRequest(CONVERSATION, offer.actionId, offer.token)),
            )

            store.conversations.setLeaf(CONVERSATION, greeting, NOW + 1)
            val otherBranch = store.repo.read(CONVERSATION)
            assertTrue(otherBranch.cells.isEmpty())
            assertEquals(0L, otherBranch.revision)
            assertTrue(store.repo.pendingChecks(CONVERSATION).isEmpty())
            assertEquals(
                listOf(RainyBookstoreStory.ACTION_LOOK_LEDGER, RainyBookstoreStory.ACTION_ENTER_FOREST),
                ActionResolver.offers(otherBranch).map { it.actionId },
            )
            assertTrue(
                ActionResolver.decide(otherBranch, offer.actionId, offer.token) is ActionDecision.Allowed,
            )

            store.conversations.setLeaf(CONVERSATION, settlement, NOW + 2)
            val restored = store.repo.read(CONVERSATION)
            assertEquals(
                "true",
                restored.cells.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }.value,
            )
            assertEquals(
                listOf(RainyBookstoreStory.ACTION_ENTER_FOREST),
                ActionResolver.offers(restored).map { it.actionId },
            )
        }

    @Test
    fun ordinaryConversationRefusesActionsWithNoSideEffects() =
        runTest {
            val store = store(bound = false)
            val token =
                OfferToken(
                    RainyBookstoreStory.ID,
                    RainyBookstoreStory.VERSION,
                    RainyBookstoreStory.SCENE_BOOKSTORE,
                    null,
                    0L,
                )

            val outcome =
                store.executor.execute(
                    ActionRequest(CONVERSATION, RainyBookstoreStory.ACTION_LOOK_LEDGER, token),
                )

            assertEquals(ActionExecution.Rejected(ActionResolver.UNAVAILABLE), outcome)
            assertTrue(store.messages.listByConversation(CONVERSATION).isEmpty())
            assertTrue(store.play.entries(CONVERSATION).isEmpty())
        }

    @Test
    fun unresolvedStoryDefinitionRefusesActionsWithNoSideEffects() =
        runTest {
            val store = store()
            val offer = offer(store, RainyBookstoreStory.ACTION_LOOK_LEDGER)
            val missing = PlayRepository(store.play, store.paths, ImmediateTransactions, StoryCatalog { null })
            val executor = ActionExecutor(store.chat, missing, RoomActionRecorder(store.play))

            val outcome = executor.execute(ActionRequest(CONVERSATION, offer.actionId, offer.token))

            assertEquals(ActionExecution.Rejected(ActionResolver.UNAVAILABLE), outcome)
            assertTrue(store.messages.listByConversation(CONVERSATION).isEmpty())
            assertTrue(store.play.entries(CONVERSATION).isEmpty())
        }

    @Test
    fun aFailingTransactionBecomesFailedWithoutLeakingAnException() =
        runTest {
            val store = store()
            val offer = offer(store, RainyBookstoreStory.ACTION_LOOK_LEDGER)
            val failing = FailingPlayStore(store.repo)
            val executor = ActionExecutor(store.chat, failing)

            val outcome = executor.execute(ActionRequest(CONVERSATION, offer.actionId, offer.token))

            assertEquals(ActionExecution.Failed("库坏了"), outcome)
            assertTrue(store.messages.listByConversation(CONVERSATION).isEmpty())
            assertTrue(store.play.entries(CONVERSATION).isEmpty())
        }

    private suspend fun store(bound: Boolean = true): Store {
        val store = Store()
        store.conversations.put(
            ConversationEntity(
                id = CONVERSATION,
                characterId = 1L,
                title = "夜谈",
                createdAt = NOW,
                updatedAt = NOW,
            ),
        )
        if (bound) store.repo.bindStory(CONVERSATION, story.binding(), NOW)
        return store
    }

    /** 在森林里、还没有消息：第一条消息的行动消息 id 就是 1，种子固定掷出失败。 */
    private suspend fun forestStore(): Store {
        val store = store()
        val moved =
            store.repo.transition(
                SceneTransitionWrite(
                    conversationId = CONVERSATION,
                    toScene = RainyBookstoreStory.SCENE_FOREST,
                    now = NOW,
                    expectedFrom = RainyBookstoreStory.SCENE_BOOKSTORE,
                    actionId = RainyBookstoreStory.ACTION_ENTER_FOREST,
                ),
            )
        assertTrue(moved is SceneTransitionResult.Applied)
        return store
    }

    private suspend fun offer(
        store: Store,
        actionId: String,
    ): ActionOffer {
        return ActionResolver.offers(store.repo.read(CONVERSATION)).first { it.actionId == actionId }
    }

    private class Store {
        val conversations = MemoryConversations()
        val messages = MemoryMessages()
        val play = MemoryPlayDao()
        val chat = ChatRepository(conversations, messages, ImmediateTransactions)
        val paths = ChatPlayPaths(conversations, messages)
        val repo = PlayRepository(play, paths, ImmediateTransactions, BuiltInStories)
        val executor = ActionExecutor(chat, repo, RoomActionRecorder(play))
    }

    private class FailingPlayStore(
        private val real: PlayStore,
    ) : PlayStore by real {
        override suspend fun <T> transact(block: suspend PlayStore.() -> T): T = error("库坏了")
    }

    private class MemoryConversations : ConversationDao {
        private val rows = mutableMapOf<Long, ConversationEntity>()

        fun put(entity: ConversationEntity) {
            rows[entity.id] = entity
        }

        fun leaf(id: Long): Long? = rows[id]?.activeLeafMessageId

        override fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>> =
            flowOf(rows.values.filter { it.characterId == characterId })

        override suspend fun getById(id: Long): ConversationEntity? = rows[id]

        override suspend fun upsert(entity: ConversationEntity): Long {
            val id = if (entity.id == 0L) (rows.keys.maxOrNull() ?: 0L) + 1 else entity.id
            rows[id] = entity.copy(id = id)
            return id
        }

        override suspend fun touch(
            id: Long,
            updatedAt: Long,
        ) {
            rows[id]?.let { rows[id] = it.copy(updatedAt = updatedAt) }
        }

        override suspend fun setLeaf(
            id: Long,
            leafId: Long,
            updatedAt: Long,
        ) {
            rows[id]?.let { rows[id] = it.copy(activeLeafMessageId = leafId, updatedAt = updatedAt) }
        }

        override suspend fun setPlayEnabled(
            id: Long,
            enabled: Boolean,
        ) {
            rows[id]?.let { rows[id] = it.copy(playEnabled = enabled) }
        }

        override suspend fun deleteById(id: Long) {
            rows.remove(id)
        }
    }

    private class MemoryMessages : MessageDao {
        private val rows = mutableListOf<MessageEntity>()
        private var nextId = 1L

        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> =
            flowOf(rows.filter { it.conversationId == conversationId })

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> =
            rows
                .filter { it.conversationId == conversationId }
                .sortedWith(compareBy({ it.createdAt }, { it.id }))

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

    private class MemoryPlayDao : PlayDao {
        private val rows = mutableListOf<PlayEntryEntity>()
        private val bindings = mutableMapOf<Long, StoryBindingEntity>()
        private var nextId = 1L

        fun entries(conversationId: Long): List<PlayEntryEntity> {
            return rows.filter { it.conversationId == conversationId }.sortedBy { it.id }
        }

        fun count(): Int = rows.size

        override suspend fun list(conversationId: Long): List<PlayEntryEntity> = entries(conversationId)

        override suspend fun insert(entity: PlayEntryEntity): Long {
            val id = nextId
            nextId += 1
            rows += entity.copy(id = id)
            return id
        }

        override suspend fun storyBinding(conversationId: Long): StoryBindingEntity? = bindings[conversationId]

        override suspend fun bindStory(entity: StoryBindingEntity): Long {
            if (entity.conversationId in bindings) return -1
            bindings[entity.conversationId] = entity
            return entity.conversationId
        }
    }

    private companion object {
        const val CONVERSATION = 1L
        const val NOW = 1_000L
    }
}
