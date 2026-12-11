package com.mistbell.tavern.ui.chat

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 结算还停在库里时再点一次，不能再开一轮检定。没有新消息时连点两次也要换事件 ID。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelPlayTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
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

    @Test
    fun twoProbesWithoutNewMessagesGetDifferentEvents() =
        runTest {
            val play = GatePlayStore()
            val viewModel = viewModel(play)
            viewModel.load(CHARACTER)

            viewModel.play(PlayAction.Probe)
            play.release.complete(Unit)
            viewModel.play(PlayAction.Probe)
            play.release.complete(Unit)

            assertEquals(2, play.checkTurnIds.size)
            assertTrue(play.checkTurnIds[1] > play.checkTurnIds[0])
        }

    /** 界面重建后事件 ID 要接着库里的最大值往上排：时钟回拨也不能把旧值再用一遍。 */
    @Test
    fun eventIdsContinueAfterTheViewModelIsRebuilt() =
        runTest {
            val play = GatePlayStore()
            // 库里已经用过的最大事件 ID 比现在的时钟还大：只有接回来才排得上去。
            val stored = System.currentTimeMillis() + STORED_AHEAD_MS
            play.storedTurnId = stored
            val viewModel = viewModel(play)
            viewModel.load(CHARACTER)

            viewModel.play(PlayAction.Probe)
            play.release.complete(Unit)

            assertEquals(1, play.checkTurnIds.size)
            assertTrue(play.checkTurnIds[0] > stored)
        }

    private fun viewModel(play: PlayStore): ChatViewModel {
        val conversation =
            ConversationEntity(
                id = CONVERSATION,
                characterId = CHARACTER,
                title = "夜谈",
                createdAt = NOW,
                updatedAt = NOW,
            )
        val host =
            TurnHost(
                chat = ChatRepository(ConversationDaoStub(conversation), MessageDaoStub()),
                providers = ProviderRepository(ProviderDaoStub(), SecretStub()),
                books = WorldBookRepository(WorldBookDaoStub()),
                settings = SettingsRepository(SettingsDaoStub()),
                memories = MemoryRepository(MemoryDaoStub()),
                bindings = BindingRepository(BindingDaoStub()),
                ledgers = LedgerRepository(LedgerDaoStub()),
                httpClient = OkHttpClient(),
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
        var storedTurnId: Long = 0L
        val checkTurnIds = mutableListOf<Long>()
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

        override suspend fun pendingCheck(conversationId: Long): StoredCheck? = check?.takeIf { it.pendingPrompt }

        override suspend fun saveCell(write: CellWrite) {
            saved.removeAll { it.path == write.cell.path }
            saved += write.cell
        }

        override suspend fun saveCheck(write: CheckWrite) {
            checkTurnIds += write.turnId
            check = write.check.copy(id = CHECK_ID, pendingPrompt = true)
        }

        override suspend fun acknowledgePrompt(
            conversationId: Long,
            checkId: Long,
        ) = Unit

        override suspend fun latestTurnId(conversationId: Long): Long = storedTurnId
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

    private class MessageDaoStub : MessageDao {
        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> = flowOf(emptyList())

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> = emptyList()

        override suspend fun insert(entity: MessageEntity): Long = entity.id

        override suspend fun updateContent(
            id: Long,
            content: String,
            traceJson: String?,
        ) = Unit

        override suspend fun deleteById(id: Long) = Unit
    }

    private class ProviderDaoStub : ProviderDao {
        override fun observeAll(): Flow<List<ProviderEntity>> = emptyFlow()

        override suspend fun getById(id: Long): ProviderEntity? = null

        override suspend fun getFirstEnabled(): ProviderEntity? = null

        override suspend fun upsert(entity: ProviderEntity): Long = entity.id

        override suspend fun deleteById(id: Long) = Unit
    }

    private class SecretStub : SecretStore {
        override fun put(
            key: String,
            value: String,
        ) = Unit

        override fun get(key: String): String? = null

        override fun delete(key: String) = Unit
    }

    private class SettingsDaoStub : SettingsDao {
        override suspend fun getValue(key: String): String? = null

        override fun observeValue(key: String): Flow<String?> = emptyFlow()

        override suspend fun upsert(entity: SettingEntity) = Unit

        override suspend fun deleteByKey(key: String) = Unit
    }

    private class WorldBookDaoStub : WorldBookDao {
        override suspend fun getByCharacter(characterId: Long): WorldBookEntity? = null

        override suspend fun getById(id: Long): WorldBookEntity? = null

        override suspend fun upsert(entity: WorldBookEntity): Long = entity.id

        override suspend fun deleteByCharacter(characterId: Long) = Unit
    }

    private class BindingDaoStub : BindingDao {
        override suspend fun insert(entity: BindingEntity): Long = entity.id

        override suspend fun firstEnabled(
            conversationId: Long,
            kind: String,
        ): BindingEntity? = null
    }

    private class LedgerDaoStub : LedgerDao {
        override suspend fun insert(entity: LedgerEntity): Long = entity.id

        override suspend fun latest(
            conversationId: Long,
            phase: String,
        ): LedgerEntity? = null
    }

    private class MemoryDaoStub : MemoryDao {
        override suspend fun listByConversation(conversationId: Long): List<MemoryEntity> = emptyList()

        override suspend fun insert(entity: MemoryEntity): Long = entity.id

        override suspend fun setStatus(
            id: Long,
            status: String,
            updatedAt: Long,
        ) = Unit
    }

    private companion object {
        const val CHARACTER = 1L
        const val CONVERSATION = 4L
        const val NOW = 1L
        const val CHECK_ID = 1L
        const val NAME = "店员"
        const val STORED_AHEAD_MS = 10_000L
    }
}
