package com.mistbell.tavern

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.scene.ActionResolver
import com.mistbell.tavern.capability.scene.ActionSeed
import com.mistbell.tavern.capability.scene.CheckSpec
import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.repository.CharacterRepository
import com.mistbell.tavern.data.repository.ChatPlayPaths
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.PlayRepository
import com.mistbell.tavern.data.repository.RoomActionRecorder
import com.mistbell.tavern.data.repository.RoomTransactionRunner
import com.mistbell.tavern.data.repository.SettingsRepository
import com.mistbell.tavern.data.repository.StoryLauncher
import com.mistbell.tavern.host.ActionExecution
import com.mistbell.tavern.host.ActionExecutor
import com.mistbell.tavern.host.ActionRequest
import com.mistbell.tavern.story.BuiltInStories
import com.mistbell.tavern.story.RainyBookstoreStory
import com.mistbell.tavern.story.ShiftCoverStory
import com.mistbell.tavern.ui.chat.GreetingSeed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * 阶段 6 端到端验收的真实 Room 版：从宿主入口进入《雨夜书店》，走完进店、线索、森林成败、
 * 回书店、换分支与关库重启；另建《代班看店》核对纯聊天对照没有场景、绑定与规则记录。
 *
 * 真实模型的记忆抽取与叙事一致性不在本用例里，留给阶段 7 的录制回放与设备实测。
 */
@RunWith(AndroidJUnit4::class)
class DemoStoryFlowTest {
    @Test
    fun rainyBookstoreFlowCoversClueForestBranchesAndRestart() =
        runBlocking {
            val file = DatabaseFile()
            try {
                val first = Fixture(file.open())
                val characterId = first.launcher.open(RainyBookstoreStory.KEY)
                assertEquals(1, first.database.characterDao().count())
                val saved = requireNotNull(first.database.characterDao().getById(characterId))
                assertEquals("林岚", saved.name)
                assertEquals(CardJson.canonical(RainyBookstoreStory.card), saved.cardJson)
                val conversation = first.conversationOf(characterId)
                assertEquals(RainyBookstoreStory.TITLE, conversation.title)
                assertEquals(true, conversation.memoryEnabled)

                val greeting =
                    requireNotNull(
                        GreetingSeed.place(first.chat, conversation.id, RainyBookstoreStory.card, "旅人"),
                    )
                assertNull(GreetingSeed.place(first.chat, conversation.id, RainyBookstoreStory.card, "旅人"))
                assertEquals(
                    RainyBookstoreStory.card.firstMessage,
                    first.chat.listMessages(conversation.id).single().content,
                )

                val initial = first.play.read(conversation.id)
                assertEquals(RainyBookstoreStory.definition.binding(), initial.scene.binding)
                assertEquals(RainyBookstoreStory.SCENE_BOOKSTORE, initial.scene.sceneId)
                assertEquals(
                    listOf(RainyBookstoreStory.ACTION_LOOK_LEDGER, RainyBookstoreStory.ACTION_ENTER_FOREST),
                    first.offers(conversation.id),
                )

                first.settle(conversation.id, RainyBookstoreStory.ACTION_LOOK_LEDGER)
                val clue = first.play.read(conversation.id)
                assertEquals(
                    "true",
                    clue.cells.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }.value,
                )
                assertFalse(first.offers(conversation.id).contains(RainyBookstoreStory.ACTION_LOOK_LEDGER))

                first.settle(conversation.id, RainyBookstoreStory.ACTION_ENTER_FOREST)
                assertEquals(
                    RainyBookstoreStory.SCENE_FOREST,
                    first.play.read(conversation.id).scene.sceneId,
                )
                assertTrue(
                    first.offers(conversation.id).containsAll(
                        listOf(
                            RainyBookstoreStory.ACTION_READ_TRACKS,
                            RainyBookstoreStory.ACTION_FOLLOW_TRACKS,
                            RainyBookstoreStory.ACTION_FOLLOW_STREAM,
                            RainyBookstoreStory.ACTION_RETURN_BOOKSTORE,
                        ),
                    ),
                )

                first.advanceUntil(conversation.id, success = false)
                first.settle(conversation.id, RainyBookstoreStory.ACTION_READ_TRACKS)
                val failed = first.play.read(conversation.id)
                assertEquals(1, failed.pendingChecks.size)
                assertFalse(failed.pendingChecks.single().success)
                assertEquals(
                    "75",
                    failed.cells.first { it.path == RainyBookstoreStory.KEY_VIGOR }.value,
                )
                assertEquals(
                    "false",
                    failed.cells.first { it.path == RainyBookstoreStory.KEY_TRACKS_VISIBLE }.value,
                )
                assertFalse(first.offers(conversation.id).contains(RainyBookstoreStory.ACTION_FOLLOW_TRACKS))
                assertEquals(1, first.chat.listMessages(conversation.id).count { it.content == "辨认足迹" })

                first.settle(conversation.id, RainyBookstoreStory.ACTION_RETURN_BOOKSTORE)
                val returnedLeaf = requireNotNull(first.chat.conversation(conversation.id)?.activeLeafMessageId)
                val afterReturn = first.play.read(conversation.id)
                assertEquals(RainyBookstoreStory.SCENE_BOOKSTORE, afterReturn.scene.sceneId)
                assertEquals(listOf(RainyBookstoreStory.ACTION_ENTER_FOREST), first.offers(conversation.id))
                assertEquals(
                    "true",
                    afterReturn.cells.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }.value,
                )
                assertEquals(
                    "75",
                    afterReturn.cells.first { it.path == RainyBookstoreStory.KEY_VIGOR }.value,
                )
                assertEquals(1, afterReturn.pendingChecks.size)

                val branch =
                    first.database.messageDao().insert(
                        MessageEntity(
                            conversationId = conversation.id,
                            role = "user",
                            content = "我只躲雨",
                            createdAt = NOW + 50,
                            parentId = greeting,
                        ),
                    )
                first.database.conversationDao().setLeaf(conversation.id, branch, NOW + 50)
                val branchView = first.play.read(conversation.id)
                assertEquals(RainyBookstoreStory.SCENE_BOOKSTORE, branchView.scene.sceneId)
                assertTrue(branchView.cells.isEmpty())
                assertTrue(branchView.pendingChecks.isEmpty())
                assertEquals(
                    listOf(RainyBookstoreStory.ACTION_LOOK_LEDGER, RainyBookstoreStory.ACTION_ENTER_FOREST),
                    first.offers(conversation.id),
                )

                first.database.conversationDao().setLeaf(conversation.id, returnedLeaf, NOW + 51)
                val restored = first.play.read(conversation.id)
                assertEquals(
                    "true",
                    restored.cells.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }.value,
                )
                assertEquals(
                    "75",
                    restored.cells.first { it.path == RainyBookstoreStory.KEY_VIGOR }.value,
                )
                assertEquals(1, restored.pendingChecks.size)

                val messages = first.chat.listMessages(conversation.id).size
                val entries = first.database.playDao().list(conversation.id).size
                val characters = first.database.characterDao().count()
                file.closeAll()

                val second = Fixture(file.open())
                assertEquals(characterId, second.launcher.open(RainyBookstoreStory.KEY))
                assertEquals(characters, second.database.characterDao().count())
                val reopened = second.conversationOf(characterId)
                assertEquals(conversation.id, reopened.id)
                assertEquals(messages, second.chat.listMessages(conversation.id).size)
                assertEquals(entries, second.database.playDao().list(conversation.id).size)
                assertNull(GreetingSeed.place(second.chat, conversation.id, RainyBookstoreStory.card, "旅人"))
                val afterRestart = second.play.read(conversation.id)
                assertEquals(RainyBookstoreStory.SCENE_BOOKSTORE, afterRestart.scene.sceneId)
                assertEquals(
                    "true",
                    afterRestart.cells.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }.value,
                )
                assertEquals(
                    "75",
                    afterRestart.cells.first { it.path == RainyBookstoreStory.KEY_VIGOR }.value,
                )
                assertEquals(1, afterRestart.pendingChecks.size)
            } finally {
                file.cleanup()
            }
        }

    @Test
    fun successfulTrackReadingKeepsVigorAndOffersFollowingTracks() =
        runBlocking {
            withFixture { fixture ->
                val characterId = fixture.launcher.open(RainyBookstoreStory.KEY)
                val conversationId = fixture.conversationOf(characterId).id
                fixture.settle(conversationId, RainyBookstoreStory.ACTION_LOOK_LEDGER)
                fixture.settle(conversationId, RainyBookstoreStory.ACTION_ENTER_FOREST)
                fixture.advanceUntil(conversationId, success = true)
                fixture.settle(conversationId, RainyBookstoreStory.ACTION_READ_TRACKS)

                val view = fixture.play.read(conversationId)
                assertEquals(1, view.pendingChecks.size)
                assertTrue(view.pendingChecks.single().success)
                val tracks =
                    view.cells.firstOrNull { it.path == RainyBookstoreStory.KEY_TRACKS_VISIBLE }?.value
                        ?: "true"
                assertEquals("true", tracks)
                val vigor =
                    view.cells.firstOrNull { it.path == RainyBookstoreStory.KEY_VIGOR }?.value
                        ?: RainyBookstoreStory.VIGOR_DEFAULT
                assertEquals(RainyBookstoreStory.VIGOR_DEFAULT, vigor)
                assertTrue(fixture.offers(conversationId).contains(RainyBookstoreStory.ACTION_FOLLOW_TRACKS))
                assertEquals(RainyBookstoreStory.SCENE_FOREST, view.scene.sceneId)
            }
        }

    @Test
    fun shiftCoverOpensPlainConversationWithoutBindingOrPlayState() =
        runBlocking {
            withFixture { fixture ->
                val characterId = fixture.launcher.open(ShiftCoverStory.KEY)
                val conversation = fixture.conversationOf(characterId)
                assertEquals(ShiftCoverStory.TITLE, conversation.title)
                assertEquals(true, conversation.memoryEnabled)
                val snapshot = fixture.play.read(conversation.id)
                assertNull(snapshot.scene.binding)
                assertNull(snapshot.scene.sceneLabel)
                assertTrue(ActionResolver.offers(snapshot).isEmpty())
                assertTrue(snapshot.cells.isEmpty())
                assertTrue(snapshot.pendingChecks.isEmpty())
                assertTrue(fixture.database.playDao().list(conversation.id).isEmpty())
                assertTrue(
                    GreetingSeed.place(fixture.chat, conversation.id, ShiftCoverStory.card, "旅人") != null,
                )

                assertEquals(characterId, fixture.launcher.open(ShiftCoverStory.KEY))
                assertEquals(1, fixture.database.characterDao().count())
                assertEquals(1, fixture.chat.observeConversations(characterId).first().size)
            }
        }

    private suspend fun withFixture(block: suspend (Fixture) -> Unit) {
        val file = DatabaseFile()
        try {
            block(Fixture(file.open()))
        } finally {
            file.cleanup()
        }
    }

    private class Fixture(val database: AppDatabase) {
        val chat =
            ChatRepository(
                database.conversationDao(),
                database.messageDao(),
                RoomTransactionRunner(database),
            )
        val play =
            PlayRepository(
                database.playDao(),
                ChatPlayPaths(database.conversationDao(), database.messageDao()),
                RoomTransactionRunner(database),
                BuiltInStories,
            )
        val launcher =
            StoryLauncher(
                characters = CharacterRepository(database.characterDao()),
                chat = chat,
                play = play,
                settings = SettingsRepository(database.settingsDao()),
                transactions = RoomTransactionRunner(database),
                clock = { NOW },
            )
        private val executor = ActionExecutor(chat, play, RoomActionRecorder(database.playDao())) { NOW }

        suspend fun conversationOf(characterId: Long): ConversationEntity = chat.observeConversations(characterId).first().first()

        suspend fun offers(conversationId: Long): List<String> = ActionResolver.offers(play.read(conversationId)).map { it.actionId }

        suspend fun settle(
            conversationId: Long,
            actionId: String,
        ) {
            val offer = ActionResolver.offers(play.read(conversationId)).firstOrNull { it.actionId == actionId }
            if (offer == null) {
                fail("行动不在可选列表里：$actionId")
                return
            }
            val outcome = executor.execute(ActionRequest(conversationId, offer.actionId, offer.token))
            if (outcome !is ActionExecution.Applied) fail("行动没能结算：$outcome")
        }

        suspend fun advanceUntil(
            conversationId: Long,
            success: Boolean,
        ) {
            val keys = RainyBookstoreStory.definition.keys
            val spec = CheckSpec(RainyBookstoreStory.KEY_VIGOR, RainyBookstoreStory.CHECK_DIFFICULTY)
            var guard = 0
            while (guard < 100) {
                val nextId = (chat.listMessages(conversationId).maxOfOrNull { it.id } ?: 0L) + 1L
                val seed = ActionSeed.of(conversationId, nextId, RainyBookstoreStory.ACTION_READ_TRACKS)
                val roll = SkillCheck.roll(emptyList(), keys, seed, spec)
                if (roll.success == success) return
                chat.appendMessage(
                    conversationId = conversationId,
                    role = MessageRole.USER,
                    content = "等雨小一点",
                    createdAt = NOW + guard,
                )
                guard += 1
            }
            error("没能找到想要的判定种子")
        }
    }

    private class DatabaseFile {
        private val context = InstrumentationRegistry.getInstrumentation().targetContext
        private val name = "mistbell-test-story-" + UUID.randomUUID() + ".db"
        private val opened = mutableListOf<AppDatabase>()

        fun open(): AppDatabase = AppDatabase.build(context, name).also { opened += it }

        fun closeAll() {
            opened.forEach { it.close() }
            opened.clear()
        }

        fun cleanup() {
            closeAll()
            context.deleteDatabase(name)
        }
    }

    private companion object {
        const val NOW = 100L
    }
}
