package com.mistbell.tavern

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.data.local.AppDatabase
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.repository.ChatPlayPaths
import com.mistbell.tavern.data.repository.PlayRepository
import com.mistbell.tavern.data.repository.RoomTransactionRunner
import com.mistbell.tavern.host.PlayAction
import com.mistbell.tavern.host.PlayActions
import com.mistbell.tavern.story.BuiltInStories
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * 用真的 Room 事务跑结算。假存储的回滚证明不了写入半路失败会不会留下半次结算。
 *
 * 库文件是这次测试自己建的，关掉时只删它，不动用户的 mistbell.db。
 */
@RunWith(AndroidJUnit4::class)
class PlaySettlementTest {
    @Test
    fun checkInsertFailureRollsBackTheVigorChange() =
        runBlocking {
            onDatabase { database ->
                val conversationId = seed(database, BuiltInPlay.VIGOR, BuiltInPlay.VIGOR_DEFAULT)
                val failing = repository(database, CheckInsertFails(database.playDao()))
                try {
                    PlayActions.run(failing, conversationId, PlayAction.Probe, failingSeed(), NOW)
                    fail("判定没写上时应当抛出，不能留下半次结算")
                } catch (error: IllegalStateException) {
                    assertEquals(CHECK_FAILED, error.message)
                }

                val stored = repository(database)
                val vigor = stored.cells(conversationId).first { it.path == BuiltInPlay.VIGOR }.value
                assertEquals(BuiltInPlay.VIGOR_DEFAULT, vigor)
                assertNull(stored.latestCheck(conversationId))
            }
        }

    /** 追加写失败时旧值还在：新事件没落库，根上的旧值仍是这条路径的唯一状态。 */
    @Test
    fun failedCellInsertKeepsTheOldCoin() =
        runBlocking {
            onDatabase { database ->
                val conversationId = seed(database, BuiltInPlay.COIN, OLD_COIN)
                val failing = repository(database, RejectNextCoin(database.playDao()))
                try {
                    PlayActions.run(
                        failing,
                        conversationId,
                        PlayAction.Write(BuiltInPlay.COIN, NEXT_COIN),
                        SEED,
                        NOW,
                    )
                    fail("新值没写上时应当抛出，不能把旧值弄丢")
                } catch (error: IllegalStateException) {
                    assertEquals(CELL_FAILED, error.message)
                }

                val stored = repository(database)
                val coin = stored.cells(conversationId).first { it.path == BuiltInPlay.COIN }.value
                assertEquals(OLD_COIN, coin)
            }
        }

    private fun repository(
        database: AppDatabase,
        dao: PlayDao = database.playDao(),
    ): PlayRepository {
        val paths = ChatPlayPaths(database.conversationDao(), database.messageDao())
        return PlayRepository(dao, paths, RoomTransactionRunner(database), BuiltInStories)
    }

    private suspend fun onDatabase(block: suspend (AppDatabase) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "mistbell-test-play-" + UUID.randomUUID() + ".db"
        val database = AppDatabase.build(context, name)
        try {
            block(database)
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    private suspend fun seed(
        database: AppDatabase,
        path: String,
        value: String,
    ): Long {
        val characterId =
            database.characterDao().upsert(
                CharacterEntity(name = "店员", cardJson = "{}", createdAt = NOW, updatedAt = NOW),
            )
        val conversationId =
            database.conversationDao().upsert(
                ConversationEntity(
                    characterId = characterId,
                    title = "夜谈",
                    createdAt = NOW,
                    updatedAt = NOW,
                ),
            )
        repository(database).saveCell(
            CellWrite(
                conversationId = conversationId,
                cell = StateCell(path, value),
                writer = BuiltInPlay.key(path)?.writer?.name ?: "",
                reason = "原值",
                turnId = NOW,
                updatedAt = NOW,
            ),
        )
        return conversationId
    }

    private fun failingSeed(): Long {
        var seed = 1L
        val cells = listOf(StateCell(BuiltInPlay.VIGOR, BuiltInPlay.VIGOR_DEFAULT))
        while (SkillCheck.resolve(cells, seed).success) seed += 1
        return seed
    }

    private class CheckInsertFails(
        private val real: PlayDao,
    ) : PlayDao by real {
        override suspend fun insert(entity: PlayEntryEntity): Long {
            if (entity.kind == "check") error(CHECK_FAILED)
            return real.insert(entity)
        }
    }

    private class RejectNextCoin(
        private val real: PlayDao,
    ) : PlayDao by real {
        override suspend fun insert(entity: PlayEntryEntity): Long {
            if (entity.kind == "cell" && entity.valueText == NEXT_COIN) error(CELL_FAILED)
            return real.insert(entity)
        }
    }

    private companion object {
        const val NOW = 1L
        const val SEED = 3L
        const val OLD_COIN = "2"
        const val NEXT_COIN = "5"
        const val CHECK_FAILED = "判定没写上"
        const val CELL_FAILED = "新值没写上"
    }
}
