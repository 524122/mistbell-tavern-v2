package com.mistbell.tavern.data.repository

import com.mistbell.tavern.capability.StateBook
import com.mistbell.tavern.capability.StateCell
import com.mistbell.tavern.capability.StoredCheck
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.play.CellWrite
import com.mistbell.tavern.data.play.CheckWrite
import com.mistbell.tavern.data.play.PlayStore

/**
 * 玩法表的读写。单元格按路径覆盖，判定只追加。
 *
 * 覆盖是先删后插，必须放在 [transactions] 里。事务外删完再插，中途失败会把旧值弄没。
 * 最近一次判定留给界面。[pendingCheck] 才是还没叙述的那一次。
 */
class PlayRepository(
    private val dao: PlayDao,
    private val transactions: TransactionRunner,
) : PlayStore {
    override suspend fun <T> transact(block: suspend PlayStore.() -> T): T {
        val store = this
        return transactions { store.block() }
    }

    override suspend fun cells(conversationId: Long): List<StateCell> {
        return dao.list(conversationId).filter { it.kind == KIND_CELL }.map { it.toCell() }
    }

    override suspend fun latestCheck(conversationId: Long): StoredCheck? {
        return dao.list(conversationId).lastOrNull { it.kind == KIND_CHECK }?.toCheck()
    }

    override suspend fun pendingCheck(conversationId: Long): StoredCheck? {
        val pending = dao.list(conversationId).lastOrNull { it.kind == KIND_CHECK && it.pendingPrompt }
        return pending?.toCheck()
    }

    override suspend fun saveCell(write: CellWrite) {
        dao.deleteCell(write.conversationId, KIND_CELL, write.cell.path)
        dao.insert(write.toEntity())
    }

    override suspend fun saveCheck(write: CheckWrite) {
        dao.insert(write.toEntity())
    }

    override suspend fun latestTurnId(conversationId: Long): Long {
        return dao.latestTurnId(conversationId) ?: 0L
    }

    override suspend fun acknowledgePrompt(
        conversationId: Long,
        checkId: Long,
    ) {
        if (checkId <= 0L) return
        dao.clearPendingUpTo(conversationId, KIND_CHECK, checkId)
    }

    private companion object {
        const val KIND_CELL = "cell"
        const val KIND_CHECK = "check"
    }
}

private fun PlayEntryEntity.toCell(): StateCell {
    return StateCell(path = path, value = valueText, locked = locked, retired = retired)
}

private fun PlayEntryEntity.toCheck(): StoredCheck {
    return StoredCheck(
        roll = roll,
        difficulty = difficulty,
        modifier = modifier,
        success = success,
        changes = valueText,
        id = id,
        pendingPrompt = pendingPrompt,
    )
}

private fun CellWrite.toEntity(): PlayEntryEntity {
    return PlayEntryEntity(
        conversationId = conversationId,
        kind = "cell",
        path = cell.path,
        valueText = cell.value,
        writer = writer,
        reason = reason,
        turnId = turnId,
        locked = cell.locked,
        retired = cell.retired,
        roll = 0,
        difficulty = 0,
        modifier = 0,
        success = false,
        schemaVersion = StateBook.SCHEMA,
        updatedAt = updatedAt,
    )
}

private fun CheckWrite.toEntity(): PlayEntryEntity {
    return PlayEntryEntity(
        conversationId = conversationId,
        kind = "check",
        path = "",
        valueText = check.changes,
        writer = "",
        reason = "",
        turnId = turnId,
        locked = false,
        retired = false,
        roll = check.roll,
        difficulty = check.difficulty,
        modifier = check.modifier,
        success = check.success,
        schemaVersion = StateBook.SCHEMA,
        updatedAt = createdAt,
        pendingPrompt = true,
    )
}
