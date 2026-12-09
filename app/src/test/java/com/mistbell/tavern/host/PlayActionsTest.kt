package com.mistbell.tavern.host

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.PlayStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 玩家写不进规则键。检定落下的体力，不能靠再写一次把旧值写回来。 */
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
                    SEED,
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
        }

    private class MemoryPlayStore : PlayStore {
        val saved = mutableListOf<StateCell>()
        private var check: StoredCheck? = null

        override suspend fun cells(conversationId: Long): List<StateCell> = saved.toList()

        override suspend fun latestCheck(conversationId: Long): StoredCheck? = check

        override suspend fun saveCell(write: CellWrite) {
            saved.removeAll { it.path == write.cell.path }
            saved += write.cell
        }

        override suspend fun saveCheck(write: CheckWrite) {
            check = write.check
        }

        fun clear() {
            saved.clear()
            check = null
        }
    }

    private companion object {
        const val CONVERSATION = 1L
        const val SEED = 3L
        const val NOW = 10L
    }
}
