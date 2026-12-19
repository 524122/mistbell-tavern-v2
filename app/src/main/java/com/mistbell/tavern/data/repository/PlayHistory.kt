package com.mistbell.tavern.data.repository

import com.mistbell.tavern.capability.PlayRecord
import com.mistbell.tavern.capability.PlayRecordKind
import com.mistbell.tavern.capability.scene.PlayEventKind
import com.mistbell.tavern.capability.scene.PlayLogEvent
import com.mistbell.tavern.data.local.entity.PlayEntryEntity

private const val ROOT_ORDER = 0

/**
 * 按活跃路径排序：锚点为空算会话根，其余按路径上的位置，同一处按行 id。
 *
 * 界面的经历、状态变化与判定历史都按这条顺序读，和折叠当前状态用的是同一份路径。
 * 路径定不下来时给 null：只留会话根上的事实，和玩法折叠的处理一致，
 * 不把别的分支的记录折进这一条路。
 */
internal fun orderedByPath(
    rows: List<PlayEntryEntity>,
    path: List<Long>?,
): List<PlayEntryEntity> {
    val positions = path.orEmpty().withIndex().associate { (index, id) -> id to index + 1 }
    return rows
        .filter { row -> row.anchorMessageId == null || positions.containsKey(row.anchorMessageId) }
        .sortedWith(
            compareBy<PlayEntryEntity> { row -> row.anchorMessageId?.let { positions[it] } ?: ROOT_ORDER }
                .thenBy { row -> row.id },
        )
}

/**
 * 一行玩法记录变成一条路径事实。
 *
 * 行动记录不参与折叠，但它同样是这条路径上的经历，所以也算进来。
 */
internal fun PlayEntryEntity.toPlayRecord(): PlayRecord? {
    if (kind == KIND_ACTION) {
        return PlayRecord(
            kind = PlayRecordKind.ACTION,
            path = path,
            value = valueText,
            writer = writer,
            reason = reason,
        )
    }
    val event = toPlayEvent()
    val recordKind = recordKindOf(event)
    return if (recordKind == null) {
        null
    } else {
        PlayRecord(
            kind = recordKind,
            path = event?.path.orEmpty(),
            value = event?.value.orEmpty(),
            writer = writer,
            reason = reason,
            check = event?.check,
        )
    }
}

/** 叙述确认是给宿主看的，不进给玩家看的记录。 */
private fun recordKindOf(event: PlayLogEvent?): PlayRecordKind? =
    when (event?.kind) {
        PlayEventKind.CELL -> PlayRecordKind.CELL
        PlayEventKind.CHECK -> PlayRecordKind.CHECK
        PlayEventKind.SCENE -> PlayRecordKind.SCENE
        else -> null
    }
