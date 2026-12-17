package com.mistbell.tavern.data.repository

import com.mistbell.tavern.capability.StateBook
import com.mistbell.tavern.data.local.dao.PlayDao
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.play.ActionWrite

internal const val KIND_ACTION = "action"

/**
 * 规则行动记录口。与状态读取分开，PlayStore 接口才能停在函数数阈值内。
 * 记录行不参与路径折叠，只留 actionId、行动文案与结果句，方便之后对账。
 */
interface ActionRecorder {
    suspend fun record(write: ActionWrite)
}

object EmptyActionRecorder : ActionRecorder {
    override suspend fun record(write: ActionWrite) = Unit
}

class RoomActionRecorder(
    private val dao: PlayDao,
) : ActionRecorder {
    override suspend fun record(write: ActionWrite) {
        dao.insert(write.toActionEntry())
    }
}

internal fun ActionWrite.toActionEntry(): PlayEntryEntity {
    return PlayEntryEntity(
        conversationId = conversationId,
        kind = KIND_ACTION,
        path = actionId,
        valueText = sentence.orEmpty(),
        writer = "RULE",
        reason = label,
        turnId = settlementId,
        locked = false,
        retired = false,
        roll = 0,
        difficulty = 0,
        modifier = 0,
        success = false,
        schemaVersion = StateBook.SCHEMA,
        updatedAt = createdAt,
        pendingPrompt = false,
        anchorMessageId = anchorMessageId,
    )
}
