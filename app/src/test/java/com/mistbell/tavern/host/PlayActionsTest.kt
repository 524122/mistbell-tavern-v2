package com.mistbell.tavern.host

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.PlayStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 玩家写不进规则键。检定落下的体力，不能靠再写一次把旧值写回来。同一次结算的记录共用一个事件 ID。 */
class PlayActionsTest {
    @Test
    fun rejectedWriteLeavesTheStoreEmpty() =
        runTest {
            val store = MemoryPlayStore()
            val error =
                PlayActions.run(
                    store,
                    CONVERSATION,
                    PlayAction.Write(BuiltInPlay.VIGOR, "10"),
                    EVENT,
                    NOW,
                )

            assertEquals("写者不对", error)
            assertTrue(store.saved.isEmpty())
        }

    @Test
    fun probeThenPlayerCannotRestoreVigor() =
        runTest {
            val store = MemoryPlayStore()
            var seed = 1L
            while (store.latestCheck(CONVERSATION)?.success != false) {
                store.clear()
                PlayActions.run(store, CONVERSATION, PlayAction.Probe, seed, NOW)
                seed += 1
            }
            val vigor = store.cells(CONVERSATION).first { it.path == BuiltInPlay.VIGOR }.value
            val error =
                PlayActions.run(
                    store,
                    CONVERSATION,
                    PlayAction.Write(BuiltInPlay.VIGOR, BuiltInPlay.VIGOR_DEFAULT),
                    seed,
                    NOW,
                )

            assertEquals("写者不对", error)
            assertEquals(vigor, store.cells(CONVERSATION).first { it.path == BuiltInPlay.VIGOR }.value)
            assertTrue(vigor.toLong() < BuiltInPlay.VIGOR_DEFAULT.toLong())
            assertTrue(store.latestCheck(CONVERSATION)?.pendingPrompt == true)
        }

    @Test
    fun failedCheckInsertKeepsTheOldVigorAndNoVerdict() =
        runTest {
            val store = MemoryPlayStore()
            store.saved += StateCell(BuiltInPlay.VIGOR, BuiltInPlay.VIGOR_DEFAULT)
            store.failCheck = true
            try {
                PlayActions.run(store, CONVERSATION, PlayAction.Probe, failingEvent(), NOW)
                fail("判定写入失败时应抛出")
            } catch (error: IllegalStateException) {
                assertEquals(CHECK_FAILED, error.message)
            }

            val vigor = store.cells(CONVERSATION).first { it.path == BuiltInPlay.VIGOR }.value
            assertEquals(BuiltInPlay.VIGOR_DEFAULT, vigor)
            assertNull(store.latestCheck(CONVERSATION))
        }

    @Test
    fun failedCellReplaceKeepsTheOldCoin() =
        runTest {
            val store = MemoryPlayStore()
            store.saved += StateCell(BuiltInPlay.COIN, OLD_COIN)
            store.failAfterDelete = true
            try {
                PlayActions.run(store, CONVERSATION, PlayAction.Write(BuiltInPlay.COIN, NEXT_COIN), EVENT, NOW)
                fail("单元格写入失败时应抛出")
            } catch (error: IllegalStateException) {
                assertEquals(CELL_FAILED, error.message)
            }

            assertEquals(OLD_COIN, store.cells(CONVERSATION).first { it.path == BuiltInPlay.COIN }.value)
        }

    @Test
    fun oneSettlementSharesOneEventId() =
        runTest {
            val store = MemoryPlayStore()

            PlayActions.run(store, CONVERSATION, PlayAction.Probe, EVENT, NOW)

            assertEquals(listOf(EVENT), store.cellWrites.map { it.turnId })
            assertEquals(EVENT, store.checkWrite?.turnId)
            assertEquals(SkillCheck.roll(EVENT), store.latestCheck(CONVERSATION)?.roll)
        }

    private fun failingEvent(): Long {
        var seed = 1L
        val cells = listOf(StateCell(BuiltInPlay.VIGOR, BuiltInPlay.VIGOR_DEFAULT))
        while (SkillCheck.resolve(cells, seed).success) seed += 1
        return seed
    }

    private class MemoryPlayStore : PlayStore {
        val saved = mutableListOf<StateCell>()
        val cellWrites = mutableListOf<CellWrite>()
        var checkWrite: CheckWrite? = null
        var failCheck: Boolean = false
        var failAfterDelete: Boolean = false
        private var check: StoredCheck? = null
        private var nextId = 1L

        override suspend fun <T> transact(block: suspend PlayStore.() -> T): T {
            val cells = saved.toList()
            val previous = check
            val previousId = nextId
            try {
                return block()
            } catch (error: RuntimeException) {
                saved.clear()
                saved.addAll(cells)
                check = previous
                nextId = previousId
                throw error
            }
        }

        override suspend fun cells(conversationId: Long): List<StateCell> = saved.toList()

        override suspend fun latestCheck(conversationId: Long): StoredCheck? = check

        override suspend fun pendingCheck(conversationId: Long): StoredCheck? = check?.takeIf { it.pendingPrompt }

        override suspend fun saveCell(write: CellWrite) {
            cellWrites += write
            saved.removeAll { it.path == write.cell.path }
            if (failAfterDelete) error(CELL_FAILED)
            saved += write.cell
        }

        override suspend fun saveCheck(write: CheckWrite) {
            if (failCheck) error(CHECK_FAILED)
            checkWrite = write
            check = write.check.copy(id = nextId, pendingPrompt = true)
            nextId += 1
        }

        override suspend fun acknowledgePrompt(
            conversationId: Long,
            checkId: Long,
        ) {
            val current = check
            if (current != null && current.id <= checkId) check = current.copy(pendingPrompt = false)
        }

        override suspend fun latestTurnId(conversationId: Long): Long = checkWrite?.turnId ?: 0L

        fun clear() {
            saved.clear()
            check = null
        }
    }

    private companion object {
        const val CONVERSATION = 1L
        const val EVENT = 3L
        const val NOW = 10L
        const val OLD_COIN = "2"
        const val NEXT_COIN = "5"
        const val CHECK_FAILED = "判定没写上"
        const val CELL_FAILED = "新值没写上"
    }
}
