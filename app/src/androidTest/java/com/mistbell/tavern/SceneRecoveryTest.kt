package com.mistbell.tavern

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.capability.scene.SceneTransitionResult
import com.mistbell.tavern.capability.scene.SceneTransitionWrite
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.MessageRole
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.scene
import com.mistbell.tavern.data.repository.ChatPlayPaths
import com.mistbell.tavern.data.repository.ChatRepository
import com.mistbell.tavern.data.repository.PlayRepository
import com.mistbell.tavern.data.repository.RoomTransactionRunner
import com.mistbell.tavern.story.BuiltInStories
import com.mistbell.tavern.story.RainyBookstoreStory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * 真实 Room 上的场景恢复：锚定在消息树上的转换与状态，
 * 切叶、回退、重启后都按活跃路径重算，分支互不污染。
 */
@RunWith(AndroidJUnit4::class)
class SceneRecoveryTest {
    @Test
    fun sceneAndPendingChecksRecoverPerBranchAcrossRestart() =
        runBlocking {
            onDatabase { database ->
                val chat = ChatRepository(database.conversationDao(), database.messageDao(), RoomTransactionRunner(database))
                val paths = ChatPlayPaths(database.conversationDao(), database.messageDao())
                val play = PlayRepository(database.playDao(), paths, RoomTransactionRunner(database), BuiltInStories)
                val conversationId = seedConversation(database)
                play.bindStory(conversationId, RainyBookstoreStory.definition.binding(), NOW)

                // 根上的已有状态：升级前留下的值，两条分支都该看得见。
                play.saveCell(cellWrite(conversationId, RainyBookstoreStory.KEY_VIGOR, "90"))
                val first = chat.appendMessage(conversationId, MessageRole.USER, "你好", createdAt = 1)
                val second = chat.appendMessage(conversationId, MessageRole.ASSISTANT, "要买书，还是躲雨？", createdAt = 2)

                val moved =
                    play.transition(
                        SceneTransitionWrite(
                            conversationId = conversationId,
                            toScene = RainyBookstoreStory.SCENE_FOREST,
                            now = NOW,
                            expectedFrom = RainyBookstoreStory.SCENE_BOOKSTORE,
                            actionId = "bookstore.enter_forest",
                        ),
                    )
                assertTrue(moved is SceneTransitionResult.Applied)
                val action = chat.appendMessage(conversationId, MessageRole.USER, "辨认足迹", createdAt = 3)
                play.saveCell(cellWrite(conversationId, RainyBookstoreStory.KEY_VIGOR, "70"))
                play.saveCheck(checkWrite(conversationId))

                assertEquals("森林岔路", play.scene(conversationId).sceneLabel)
                assertEquals("70", play.cells(conversationId).first { it.path == RainyBookstoreStory.KEY_VIGOR }.value)
                val pending = play.pendingChecks(conversationId)
                assertEquals(1, pending.size)

                // 从第一条消息另开一片叶：没有进森林的转换，也没有那一支的体力与判定。
                val branch = insertMessage(database, conversationId, "user", "躲雨", parentId = first, createdAt = 4)
                database.conversationDao().setLeaf(conversationId, branch, NOW)
                val branchScene = play.scene(conversationId)
                assertEquals("雨夜书店", branchScene.sceneLabel)
                assertEquals("90", play.cells(conversationId).first { it.path == RainyBookstoreStory.KEY_VIGOR }.value)
                assertTrue(play.pendingChecks(conversationId).isEmpty())

                // 切回原分支：场景、扣减与待叙述判定一起回来。
                database.conversationDao().setLeaf(conversationId, action, NOW)
                assertEquals("森林岔路", play.scene(conversationId).sceneLabel)
                assertEquals("70", play.cells(conversationId).first { it.path == RainyBookstoreStory.KEY_VIGOR }.value)
                assertEquals(1, play.pendingChecks(conversationId).size)

                // 模拟重启：重新构造仓库，从库里按路径重算。
                val restartedPaths = ChatPlayPaths(database.conversationDao(), database.messageDao())
                val restarted = PlayRepository(database.playDao(), restartedPaths, RoomTransactionRunner(database), BuiltInStories)
                assertEquals("森林岔路", restarted.scene(conversationId).sceneLabel)
                assertEquals(1, restarted.pendingChecks(conversationId).size)

                // 新助手叶上确认判定：只在这一片叶生效；回到行动消息本身又是一条未确认的路径。
                val reply = insertMessage(database, conversationId, "assistant", "雨水冲散了足迹。", parentId = action, createdAt = 5)
                database.conversationDao().setLeaf(conversationId, reply, NOW)
                restarted.acknowledgeNarration(conversationId, listOf(pending[0].id), reply, NOW)
                assertTrue(restarted.pendingChecks(conversationId).isEmpty())
                database.conversationDao().setLeaf(conversationId, action, NOW)
                assertEquals(1, restarted.pendingChecks(conversationId).size)

                // 回到根：初始场景重新成立。
                database.conversationDao().setLeaf(conversationId, second, NOW)
                assertEquals(2L, second)
                assertEquals("森林岔路", restarted.scene(conversationId).sceneLabel)
                database.conversationDao().setLeaf(conversationId, first, NOW)
                assertEquals("雨夜书店", restarted.scene(conversationId).sceneLabel)
                assertEquals("90", restarted.cells(conversationId).first { it.path == RainyBookstoreStory.KEY_VIGOR }.value)
            }
        }

    private suspend fun seedConversation(database: AppDatabase): Long {
        val characterId =
            database.characterDao().upsert(
                CharacterEntity(name = "林岚", cardJson = "{}", createdAt = NOW, updatedAt = NOW),
            )
        return database.conversationDao().upsert(
            ConversationEntity(characterId = characterId, title = "雨夜书店", createdAt = NOW, updatedAt = NOW),
        )
    }

    private suspend fun insertMessage(
        database: AppDatabase,
        conversationId: Long,
        role: String,
        content: String,
        parentId: Long?,
        createdAt: Long,
    ): Long {
        return database.messageDao().insert(
            MessageEntity(
                conversationId = conversationId,
                role = role,
                content = content,
                createdAt = createdAt,
                parentId = parentId,
            ),
        )
    }

    private fun cellWrite(
        conversationId: Long,
        path: String,
        value: String,
    ) = CellWrite(
        conversationId = conversationId,
        cell = com.mistbell.tavern.capability.StateCell(path, value),
        writer = "RULE",
        reason = "测试",
        turnId = NOW,
        updatedAt = NOW,
    )

    private fun checkWrite(conversationId: Long) =
        CheckWrite(
            conversationId = conversationId,
            check = StoredCheck(4, 12, 8, false, "体力 90 改为 70。"),
            turnId = NOW,
            createdAt = NOW,
        )

    private suspend fun onDatabase(block: suspend (AppDatabase) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "mistbell-test-scene-" + UUID.randomUUID() + ".db"
        val database = AppDatabase.build(context, name)
        try {
            block(database)
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    private companion object {
        const val NOW = 100L
    }
}
