package com.mistbell.tavern

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.scene.ActionResolver
import com.mistbell.tavern.capability.scene.ActionSeed
import com.mistbell.tavern.capability.scene.CheckSpec
import com.mistbell.tavern.capability.scene.SceneTransitionResult
import com.mistbell.tavern.capability.scene.SceneTransitionWrite
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.repository.ChatPlayPaths
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.PlayRepository
import com.mistbell.tavern.data.repository.RoomActionRecorder
import com.mistbell.tavern.data.repository.RoomTransactionRunner
import com.mistbell.tavern.host.ActionExecution
import com.mistbell.tavern.host.ActionExecutor
import com.mistbell.tavern.host.ActionRequest
import com.mistbell.tavern.story.BuiltInStories
import com.mistbell.tavern.story.RainyBookstoreStory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * 用真的 Room 事务跑规则行动结算。
 *
 * 失败必须整笔回滚：行动消息、状态、场景转换、判定与行动记录一起撤回，令牌仍然可用；
 * 切分支后状态与待叙述判定只沿活跃路径生效。库文件自己建，结束时只删它。
 */
@RunWith(AndroidJUnit4::class)
class ActionSettlementTest {
    @Test
    fun failedSettlementRollsBackAndRetrySucceedsWithTheSameToken() =
        runBlocking {
            onDatabase { database ->
                val story = RainyBookstoreStory.definition
                val conversationId = seedConversation(database)
                val repo = repository(database)
                repo.bindStory(conversationId, story.binding(), NOW)
                val chat = chat(database)
                chat.appendMessage(
                    conversationId = conversationId,
                    role = MessageRole.ASSISTANT,
                    content = "林岚抬头。",
                    createdAt = NOW,
                )
                val moved =
                    repo.transition(
                        SceneTransitionWrite(
                            conversationId = conversationId,
                            toScene = RainyBookstoreStory.SCENE_FOREST,
                            now = NOW,
                            expectedFrom = RainyBookstoreStory.SCENE_BOOKSTORE,
                            actionId = RainyBookstoreStory.ACTION_ENTER_FOREST,
                        ),
                    )
                assertTrue(moved is SceneTransitionResult.Applied)
                advanceToFailure(chat, conversationId)
                val offer =
                    ActionResolver.offers(repository(database).read(conversationId))
                        .first { it.actionId == RainyBookstoreStory.ACTION_READ_TRACKS }

                val leafBefore = chat.conversation(conversationId)?.activeLeafMessageId
                val messagesBefore = chat.listMessages(conversationId).size
                val entriesBefore = database.playDao().list(conversationId).size
                val failingDao = CheckInsertFails(database.playDao())
                val failing =
                    ActionExecutor(
                        chat = chat(database),
                        play = repository(database, failingDao),
                        recorder = RoomActionRecorder(failingDao),
                        clock = { NOW },
                    )

                val failed = failing.execute(ActionRequest(conversationId, offer.actionId, offer.token))

                assertTrue(failed is ActionExecution.Failed)
                assertEquals(CHECK_FAILED, (failed as ActionExecution.Failed).reason)
                assertEquals(leafBefore, chat.conversation(conversationId)?.activeLeafMessageId)
                assertEquals(messagesBefore, chat.listMessages(conversationId).size)
                assertEquals(entriesBefore, database.playDao().list(conversationId).size)
                assertTrue(chat.listMessages(conversationId).none { it.content == "辨认足迹" })
                val afterFailure = repository(database).read(conversationId)
                assertTrue(afterFailure.cells.isEmpty())
                assertTrue(afterFailure.pendingChecks.isEmpty())
                assertEquals(RainyBookstoreStory.SCENE_FOREST, afterFailure.scene.sceneId)

                val retry =
                    ActionExecutor(
                        chat,
                        repository(database),
                        RoomActionRecorder(database.playDao()),
                    ) { NOW }
                val applied =
                    retry.execute(ActionRequest(conversationId, offer.actionId, offer.token))
                        as ActionExecution.Applied

                val check = applied.result.check!!
                assertFalse(check.success)
                assertEquals(1, repository(database).pendingChecks(conversationId).size)
                assertEquals(
                    "75",
                    repository(database).cells(conversationId)
                        .first { it.path == RainyBookstoreStory.KEY_VIGOR }.value,
                )
                assertEquals(
                    RainyBookstoreStory.SCENE_FOREST,
                    repository(database).read(conversationId).scene.sceneId,
                )
                val record = database.playDao().list(conversationId).single { it.kind == "action" }
                assertEquals(RainyBookstoreStory.ACTION_READ_TRACKS, record.path)
                assertEquals(applied.actionMessageId, record.anchorMessageId)
                assertEquals(chat.conversation(conversationId)?.activeLeafMessageId, applied.actionMessageId)

                val entriesAfter = database.playDao().list(conversationId).size
                val messagesAfter = chat.listMessages(conversationId).size
                val duplicate = retry.execute(ActionRequest(conversationId, offer.actionId, offer.token))
                assertEquals(ActionExecution.Rejected(ActionResolver.STALE), duplicate)
                assertEquals(entriesAfter, database.playDao().list(conversationId).size)
                assertEquals(messagesAfter, chat.listMessages(conversationId).size)

                database.conversationDao().setLeaf(conversationId, leafBefore!!, NOW + 1)
                val otherBranch = repository(database).read(conversationId)
                assertTrue(otherBranch.cells.isEmpty())
                assertTrue(otherBranch.pendingChecks.isEmpty())
                assertEquals(RainyBookstoreStory.SCENE_FOREST, otherBranch.scene.sceneId)

                database.conversationDao().setLeaf(conversationId, applied.actionMessageId, NOW + 2)
                val restored = repository(database).read(conversationId)
                assertEquals(
                    "75",
                    restored.cells.first { it.path == RainyBookstoreStory.KEY_VIGOR }.value,
                )
                assertEquals(1, restored.pendingChecks.size)
            }
        }

    @Test
    fun movingBackToTheBookstoreKeepsTheClueAndDropsForestActions() =
        runBlocking {
            onDatabase { database ->
                val story = RainyBookstoreStory.definition
                val conversationId = seedConversation(database)
                val repo = repository(database)
                repo.bindStory(conversationId, story.binding(), NOW)
                val chat = chat(database)
                val executor = ActionExecutor(chat, repo, RoomActionRecorder(database.playDao())) { NOW }

                settle(database, executor, conversationId, RainyBookstoreStory.ACTION_LOOK_LEDGER)
                settle(database, executor, conversationId, RainyBookstoreStory.ACTION_ENTER_FOREST)
                val forest = repository(database).read(conversationId)
                assertEquals(RainyBookstoreStory.SCENE_FOREST, forest.scene.sceneId)
                assertTrue(
                    ActionResolver.offers(forest).any { it.actionId == RainyBookstoreStory.ACTION_READ_TRACKS },
                )
                settle(database, executor, conversationId, RainyBookstoreStory.ACTION_RETURN_BOOKSTORE)

                val back = repository(database).read(conversationId)
                assertEquals(RainyBookstoreStory.SCENE_BOOKSTORE, back.scene.sceneId)
                assertEquals(
                    listOf(RainyBookstoreStory.ACTION_ENTER_FOREST),
                    ActionResolver.offers(back).map { it.actionId },
                )
                assertEquals(
                    "true",
                    back.cells.first { it.path == RainyBookstoreStory.KEY_CLUE_BELL }.value,
                )
                assertEquals(
                    3,
                    chat.listMessages(conversationId).count { it.role == "user" },
                )
                assertEquals(
                    3,
                    database.playDao().list(conversationId).count { it.kind == "action" },
                )
            }
        }

    private suspend fun settle(
        database: AppDatabase,
        executor: ActionExecutor,
        conversationId: Long,
        actionId: String,
    ) {
        val offer =
            ActionResolver.offers(repository(database).read(conversationId))
                .first { it.actionId == actionId }
        val outcome = executor.execute(ActionRequest(conversationId, offer.actionId, offer.token))
        if (outcome !is ActionExecution.Applied) fail("行动没能结算：$outcome")
    }

    private suspend fun advanceToFailure(
        chat: ChatRepository,
        conversationId: Long,
    ) {
        val keys = RainyBookstoreStory.definition.keys
        val spec = CheckSpec(RainyBookstoreStory.KEY_VIGOR, RainyBookstoreStory.CHECK_DIFFICULTY)
        var guard = 0
        while (guard < 100) {
            val nextId = (chat.listMessages(conversationId).maxOfOrNull { it.id } ?: 0L) + 1L
            val seed = ActionSeed.of(conversationId, nextId, RainyBookstoreStory.ACTION_READ_TRACKS)
            val roll = SkillCheck.roll(emptyList(), keys, seed, spec)
            if (!roll.success) return
            chat.appendMessage(
                conversationId = conversationId,
                role = MessageRole.USER,
                content = "等雨小一点",
                createdAt = NOW + guard,
            )
            guard += 1
        }
        error("没能找到失败的种子")
    }

    private fun chat(database: AppDatabase): ChatRepository =
        ChatRepository(
            database.conversationDao(),
            database.messageDao(),
            RoomTransactionRunner(database),
        )

    private fun repository(
        database: AppDatabase,
        dao: PlayDao = database.playDao(),
    ): PlayRepository =
        PlayRepository(
            dao,
            ChatPlayPaths(database.conversationDao(), database.messageDao()),
            RoomTransactionRunner(database),
            BuiltInStories,
        )

    private suspend fun seedConversation(database: AppDatabase): Long {
        val characterId =
            database.characterDao().upsert(
                CharacterEntity(name = "店员", cardJson = "{}", createdAt = NOW, updatedAt = NOW),
            )
        return database.conversationDao().upsert(
            ConversationEntity(
                characterId = characterId,
                title = "夜谈",
                createdAt = NOW,
                updatedAt = NOW,
            ),
        )
    }

    private suspend fun onDatabase(block: suspend (AppDatabase) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "mistbell-test-action-" + UUID.randomUUID() + ".db"
        val database = AppDatabase.build(context, name)
        try {
            block(database)
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    private class CheckInsertFails(
        private val real: PlayDao,
    ) : PlayDao by real {
        override suspend fun insert(entity: PlayEntryEntity): Long {
            if (entity.kind == "check") error(CHECK_FAILED)
            return real.insert(entity)
        }
    }

    private companion object {
        const val NOW = 1L
        const val CHECK_FAILED = "判定写入失败"
    }
}
