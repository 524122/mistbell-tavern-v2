package com.mistbell.tavern.data.repository

import com.mistbell.tavern.capability.scene.StoryBinding
import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.local.dao.CharacterDao
import com.mistbell.tavern.data.local.dao.ConversationDao
import com.mistbell.tavern.data.local.dao.MessageDao
import com.mistbell.tavern.data.local.dao.SettingsDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import com.mistbell.tavern.data.play.EmptyPlayStore
import com.mistbell.tavern.data.play.PlayStore
import com.mistbell.tavern.story.RainyBookstoreStory
import com.mistbell.tavern.story.ShiftCoverStory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 内置故事入口的纯 JVM 回归：用假 DAO 与假玩法存储验证宿主只按玩家点击发起。
 *
 * 只有点了「开始」才创建内置角色、会话并写绑定；重复进入复用同一个角色与会话；
 * 没有规则的故事不写绑定；标记指向已删角色时重建，不留孤儿或重复角色。
 */
class StoryLauncherTest {
    @Test
    fun opensRainyBookstoreWithBindingAndReusesSameCharacterAndConversation() =
        runTest {
            val world = World()
            val first = world.launcher(now = 1000L).open(RainyBookstoreStory.KEY)
            assertEquals(1, world.characters.rows.size)
            val entity = requireNotNull(world.characters.getById(first))
            assertEquals("林岚", entity.name)
            assertEquals(CardJson.canonical(RainyBookstoreStory.card), entity.cardJson)
            val conversation = world.conversations.rows.single()
            assertEquals(RainyBookstoreStory.TITLE, conversation.title)
            assertEquals(true, conversation.memoryEnabled)
            assertEquals(RainyBookstoreStory.definition.binding(), world.play.bound[conversation.id])
            assertEquals("1", world.settings.values["builtin_story.rainy_bookstore"])

            val second = world.launcher(now = 2000L).open(RainyBookstoreStory.KEY)
            assertEquals(first, second)
            assertEquals(1, world.characters.rows.size)
            assertEquals(1, world.conversations.rows.size)
            assertEquals(1, world.play.writes)
        }

    @Test
    fun opensShiftCoverWithConversationButNoBindingOrState() =
        runTest {
            val world = World()
            val characterId = world.launcher(now = 1000L).open(ShiftCoverStory.KEY)
            assertEquals(1, world.characters.rows.size)
            val conversation = world.conversations.rows.single()
            assertEquals(ShiftCoverStory.TITLE, conversation.title)
            assertEquals(true, conversation.memoryEnabled)
            assertTrue(world.play.bound.isEmpty())
            assertTrue(world.play.cells(conversation.id).isEmpty())
            assertEquals(1, world.launcher(now = 2000L).open(ShiftCoverStory.KEY))
            assertEquals(1, world.conversations.rows.size)
            assertEquals(1, world.characters.count())
            assertTrue(characterId > 0)
        }

    @Test
    fun staleMarkerRebuildsCharacterAndConversation() =
        runTest {
            val world = World()
            world.settings.values["builtin_story.rainy_bookstore"] = "99"
            val id = world.launcher(now = 1000L).open(RainyBookstoreStory.KEY)
            assertEquals(1, id)
            assertEquals(1, world.characters.rows.size)
            assertEquals("1", world.settings.values["builtin_story.rainy_bookstore"])
            val conversation = world.conversations.rows.single()
            assertEquals(RainyBookstoreStory.definition.binding(), world.play.bound[conversation.id])
        }

    @Test
    fun unknownStoryKeyFailsWithoutWrites() =
        runTest {
            val world = World()
            try {
                world.launcher(now = 1000L).open("no_such_story")
                fail("未知故事键应当抛出")
            } catch (error: IllegalStateException) {
                assertEquals("没有这个内置故事", error.message)
            }
            assertTrue(world.characters.rows.isEmpty())
            assertTrue(world.conversations.rows.isEmpty())
            assertTrue(world.play.bound.isEmpty())
            assertNull(world.settings.values["builtin_story.no_such_story"])
        }

    private class World {
        val characters = FakeCharacters()
        val conversations = FakeConversations()
        val settings = FakeSettings()
        val play = RecordingPlay()
        private val characterRepository = CharacterRepository(characters)
        private val chatRepository = ChatRepository(conversations, FakeMessages())

        fun launcher(now: Long): StoryLauncher =
            StoryLauncher(
                characters = characterRepository,
                chat = chatRepository,
                play = play,
                settings = SettingsRepository(settings),
                transactions = ImmediateTransactions,
                clock = { now },
            )
    }

    private class RecordingPlay : PlayStore by EmptyPlayStore {
        val bound = mutableMapOf<Long, StoryBinding>()
        var writes = 0

        override suspend fun bindStory(
            conversationId: Long,
            binding: StoryBinding,
            now: Long,
        ) {
            // 与仓库里的 INSERT IGNORE 一致：同一会话只认第一次绑定。
            if (bound.containsKey(conversationId)) return
            bound[conversationId] = binding
            writes += 1
        }
    }

    private class FakeSettings : SettingsDao {
        val values = mutableMapOf<String, String?>()

        override suspend fun getValue(key: String): String? = values[key]

        override fun observeValue(key: String): Flow<String?> = MutableStateFlow(values[key])

        override suspend fun upsert(entity: SettingEntity) {
            values[entity.key] = entity.value
        }

        override suspend fun deleteByKey(key: String) {
            values.remove(key)
        }

        override suspend fun listAll(): List<SettingEntity> = error("unused")

        override suspend fun deleteAll() = error("unused")
    }

    private class FakeCharacters : CharacterDao {
        val rows = mutableListOf<CharacterEntity>()

        override fun observeAll(): Flow<List<CharacterEntity>> = MutableStateFlow(rows.toList())

        override suspend fun getById(id: Long): CharacterEntity? = rows.firstOrNull { it.id == id }

        override suspend fun findByName(name: String): CharacterEntity? = rows.firstOrNull { it.name == name }

        override suspend fun listWithoutPortrait(): List<CharacterEntity> = rows.filter { it.portraitKey == null }

        override suspend fun listPortraitKeys(): List<String> = rows.mapNotNull { it.portraitKey }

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

        override suspend fun upsert(entity: CharacterEntity): Long {
            val id = if (entity.id == 0L) rows.size + 1L else entity.id
            rows.removeAll { it.id == id }
            rows += entity.copy(id = id)
            return id
        }

        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }

        override suspend fun count(): Int = rows.size
    }

    private class FakeConversations : ConversationDao {
        val rows = mutableListOf<ConversationEntity>()
        private var nextId = 1L

        override fun observeByCharacter(characterId: Long): Flow<List<ConversationEntity>> =
            MutableStateFlow(rows.filter { it.characterId == characterId })

        override suspend fun getById(id: Long): ConversationEntity? = rows.firstOrNull { it.id == id }

        override suspend fun upsert(entity: ConversationEntity): Long {
            val id = if (entity.id == 0L) nextId++ else entity.id
            rows.removeAll { it.id == id }
            rows += entity.copy(id = id)
            return id
        }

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

        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }
    }

    private class FakeMessages : MessageDao {
        override fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>> = emptyFlow()

        override suspend fun listByConversation(conversationId: Long): List<MessageEntity> = emptyList()

        override suspend fun hasAnyMessage(conversationId: Long): Boolean = false

        override suspend fun insert(entity: MessageEntity): Long = 0L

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
}
