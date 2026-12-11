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
 * [eventId] 既是检定的随机种子，也是这次结算写下的每一行的 turnId：
 * 同一次结算的单元格和判定能对上，回放时拿同一个事件 ID 就能掷出同一个数。这里不读时钟。
 */
object PlayActions {
    suspend fun run(
        store: PlayStore,
        conversationId: Long,
        action: PlayAction,
        eventId: Long,
        now: Long,
    ): String? {
        // 开关由界面自己落库。这里不进事务，避免把开或关算成一次结算。
        if (action is PlayAction.SetEnabled) return null
        val settlement = Settlement(conversationId, eventId, now)
        return store.transact {
            val cells = cells(conversationId)
            when (action) {
                is PlayAction.Write -> write(this, cells, action, settlement)
                PlayAction.Probe -> probe(this, cells, settlement)
                is PlayAction.SetEnabled -> null
            }
        }
    }

    private suspend fun write(
        store: PlayStore,
        cells: List<StateCell>,
        action: PlayAction.Write,
        settlement: Settlement,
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
                store.saveCell(cellWrite(settlement, result.cell, "玩家写入"))
                null
            }
        }
    }

    private suspend fun probe(
        store: PlayStore,
        cells: List<StateCell>,
        settlement: Settlement,
    ): String? {
        val outcome = SkillCheck.resolve(cells, settlement.eventId)
        outcome.writes.forEach { cell ->
            store.saveCell(cellWrite(settlement, cell, BuiltInPlay.CHECK_NAME))
        }
        store.saveCheck(
            CheckWrite(
                conversationId = settlement.conversationId,
                check =
                    StoredCheck(
                        roll = outcome.roll,
                        difficulty = outcome.difficulty,
                        modifier = outcome.modifier,
                        success = outcome.success,
                        changes = outcome.changes,
                    ),
                turnId = settlement.eventId,
                createdAt = settlement.now,
            ),
        )
        return null
    }

    private fun cellWrite(
        settlement: Settlement,
        cell: StateCell,
        reason: String,
    ): CellWrite {
        val writer = BuiltInPlay.key(cell.path)?.writer?.name ?: ""
        return CellWrite(
            conversationId = settlement.conversationId,
            cell = cell,
            writer = writer,
            reason = reason,
            turnId = settlement.eventId,
            updatedAt = settlement.now,
        )
    }

    /** 一次结算共用的三样：会话、事件 ID（种子和 turnId）、时间戳。 */
    private data class Settlement(
        val conversationId: Long,
        val eventId: Long,
        val now: Long,
    )
}
