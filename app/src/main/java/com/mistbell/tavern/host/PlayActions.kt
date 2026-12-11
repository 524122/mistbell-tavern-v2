package com.mistbell.tavern.host

import com.mistbell.tavern.capability.BuiltInPlay
import com.mistbell.tavern.capability.SkillCheck
import com.mistbell.tavern.capability.StateBook
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StateResult
import com.mistbell.tavern.capability.StateWrite
import com.mistbell.tavern.capability.StateWriter
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.PlayStore

/** 玩家在界面上做的一件事。模型回复不能变成这种动作。开关不写状态。 */
sealed class PlayAction {
    data class Write(
        val path: String,
        val value: String,
    ) : PlayAction()

    data object Probe : PlayAction()

    data class SetEnabled(
        val enabled: Boolean,
    ) : PlayAction()
}

/**
 * 把界面动作结算成状态。
 *
 * 读取、结算、改状态、记判定在同一次 [PlayStore.transact] 里。
 * 中途失败会一起撤回，不会只扣体力，也不会把旧单元格删掉。
 * 检定的随机数用调用方给的种子。这里不读时钟，回放时种子相同，结果就相同。
 */
object PlayActions {
    suspend fun run(
        store: PlayStore,
        conversationId: Long,
        action: PlayAction,
        seed: Long,
        now: Long,
    ): String? {
        // 开关由界面自己落库。这里不进事务，避免把开或关算成一次结算。
        if (action is PlayAction.SetEnabled) return null
        return store.transact {
            val cells = cells(conversationId)
            when (action) {
                is PlayAction.Write -> write(this, conversationId, cells, action, now)
                PlayAction.Probe -> probe(this, conversationId, cells, seed, now)
                is PlayAction.SetEnabled -> null
            }
        }
    }

    private suspend fun write(
        store: PlayStore,
        conversationId: Long,
        cells: List<StateCell>,
        action: PlayAction.Write,
        now: Long,
    ): String? {
        val result =
            StateBook.apply(
                BuiltInPlay.keys,
                cells,
                StateWrite(action.path, action.value, StateWriter.PLAYER),
            )
        return when (result) {
            is StateResult.Rejected -> result.reason
            is StateResult.Applied -> {
                store.saveCell(cellWrite(conversationId, result.cell, "玩家写入", now))
                null
            }
        }
    }

    private suspend fun probe(
        store: PlayStore,
        conversationId: Long,
        cells: List<StateCell>,
        seed: Long,
        now: Long,
    ): String? {
        val outcome = SkillCheck.resolve(cells, seed)
        outcome.writes.forEach { cell ->
            store.saveCell(cellWrite(conversationId, cell, BuiltInPlay.CHECK_NAME, now))
        }
        store.saveCheck(
            CheckWrite(
                conversationId = conversationId,
                check =
                    StoredCheck(
                        roll = outcome.roll,
                        difficulty = outcome.difficulty,
                        modifier = outcome.modifier,
                        success = outcome.success,
                        changes = outcome.changes,
                    ),
                turnId = seed,
                createdAt = now,
            ),
        )
        return null
    }

    private fun cellWrite(
        conversationId: Long,
        cell: StateCell,
        reason: String,
        now: Long,
    ): CellWrite {
        val writer = BuiltInPlay.key(cell.path)?.writer?.name ?: ""
        return CellWrite(
            conversationId = conversationId,
            cell = cell,
            writer = writer,
            reason = reason,
            turnId = now,
            updatedAt = now,
        )
    }
}
