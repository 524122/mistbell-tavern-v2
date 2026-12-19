package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.repository.KIND_ACK
import com.mistbell.tavern.data.repository.KIND_CHECK

/**
 * 写事实。锁定的状态原样带走，玩家锁过的事实恢复后仍是锁着的。
 *
 * 这一组函数负责把记忆、玩法、绑定、账本与设置写回去。
 * 这些表都挂在会话下面，会话不在备份里就整条跳过。
 */
internal suspend fun BackupWriter.insertMemories(
    source: List<BackupMemory>,
    conversationIds: Map<Long, Long>,
    messageIds: Map<Long, Long>,
) {
    for (memory in source) {
        val conversationId = conversationIds[memory.conversationId]
        if (conversationId != null) {
            insertMemory(
                MemoryEntity(
                    conversationId = conversationId,
                    subject = memory.subject,
                    relation = memory.relation,
                    objectText = memory.objectText,
                    memoryType = memory.memoryType,
                    status = memory.status,
                    sourceMessageId = memory.sourceMessageId?.let { messageIds[it] },
                    rawText = memory.rawText,
                    importance = memory.importance,
                    createdAt = memory.createdAt,
                    updatedAt = memory.updatedAt,
                ),
            )
        }
    }
}

/**
 * 写玩法记录：状态单元格、行动与判定都在这张表里。
 *
 * 两处引用要重连：
 * - 「已经叙述过」的确认行里 path 存的是判定的 id。判定插进去换了新 id，
 *   这条路径要跟着换，不然确认落空，那个判定会被再叙述一次；
 * - turn_id 只在它确实是消息 id 时才重映射：规则结算与行动记录写的是消息 id，
 *   玩家写入与场景转换写的是时间戳，判定写的是随机种子。
 *   一律当消息 id 处理，时间戳与种子会被抹成 0。
 *
 * 分两趟写：先写判定与状态，拿到判定的新 id，再写确认行。
 * 这样确认行不管排在判定前还是后，都能找到该指向的判定，
 * 不靠「源库里确认行一定写在判定之后」这个假设。
 */
internal suspend fun BackupWriter.insertPlayEntries(
    source: List<BackupPlayEntry>,
    conversationIds: Map<Long, Long>,
    messageIds: Map<Long, Long>,
    sourceMessageIds: Set<Long>,
) {
    val checkIds = mutableMapOf<Long, Long>()
    for (entry in source) {
        if (entry.kind == KIND_ACK) continue
        val id = writePlayEntry(entry, conversationIds, messageIds, sourceMessageIds, entry.path)
        if (id != null && entry.kind == KIND_CHECK) checkIds[entry.id] = id
    }
    for (entry in source) {
        if (entry.kind != KIND_ACK) continue
        val checkId = entry.path.toLongOrNull()
        val restored = checkId?.let { checkIds[it] }
        if (restored != null) {
            writePlayEntry(entry, conversationIds, messageIds, sourceMessageIds, restored.toString())
        }
    }
}

/**
 * 写一行玩法记录。会话不在备份里就不写，返回 null。
 *
 * [path] 由调用方给：普通行用它自己的路径，确认行给恢复后的判定 id。
 */
private suspend fun BackupWriter.writePlayEntry(
    entry: BackupPlayEntry,
    conversationIds: Map<Long, Long>,
    messageIds: Map<Long, Long>,
    sourceMessageIds: Set<Long>,
    path: String,
): Long? {
    val conversationId = conversationIds[entry.conversationId] ?: return null
    return insertPlayEntry(
        playEntity(
            entry = entry,
            conversationId = conversationId,
            path = path,
            turnId = remapTurnId(entry.turnId, messageIds, sourceMessageIds),
            anchorMessageId = entry.anchorMessageId?.let { messageIds[it] },
        ),
    )
}

/** 玩法记录写回时的那一行。 */
private fun playEntity(
    entry: BackupPlayEntry,
    conversationId: Long,
    path: String,
    turnId: Long,
    anchorMessageId: Long?,
): PlayEntryEntity =
    PlayEntryEntity(
        conversationId = conversationId,
        kind = entry.kind,
        path = path,
        valueText = entry.valueText,
        writer = entry.writer,
        reason = entry.reason,
        turnId = turnId,
        locked = entry.locked,
        retired = entry.retired,
        roll = entry.roll,
        difficulty = entry.difficulty,
        modifier = entry.modifier,
        success = entry.success,
        schemaVersion = entry.schemaVersion,
        updatedAt = entry.updatedAt,
        pendingPrompt = entry.pendingPrompt,
        anchorMessageId = anchorMessageId,
    )

/**
 * turn_id 只在它确实是消息 id 时才重映射。
 *
 * 当成消息 id 一律重映射，时间戳与随机种子会被抹成 0，
 * 那一列记的「这次是第几回合」就丢了。
 */
private fun remapTurnId(
    turnId: Long,
    messageIds: Map<Long, Long>,
    sourceMessageIds: Set<Long>,
): Long = if (turnId in sourceMessageIds) messageIds[turnId] ?: 0L else turnId

/** 写场景绑定。会话换了 id，绑定要跟着换。 */
internal suspend fun BackupWriter.insertStoryBindings(
    source: List<BackupStoryBinding>,
    conversationIds: Map<Long, Long>,
) {
    for (binding in source) {
        val conversationId = conversationIds[binding.conversationId]
        if (conversationId != null) {
            bindStory(
                StoryBindingEntity(
                    conversationId = conversationId,
                    storyId = binding.storyId,
                    storyVersion = binding.storyVersion,
                    storyDigest = binding.storyDigest,
                    createdAt = binding.createdAt,
                ),
            )
        }
    }
}

/** 写资料绑定。世界书不在备份里的绑定跳过：绑不到东西的绑定没有意义。 */
internal suspend fun BackupExtraWriter.insertBindings(
    source: List<BackupBinding>,
    conversationIds: Map<Long, Long>,
    bookIds: Map<Long, Long>,
) {
    for (binding in source) {
        val conversationId = conversationIds[binding.conversationId]
        val refId = bookIds[binding.refId]
        if (conversationId != null && refId != null) {
            insertBinding(
                BindingEntity(
                    conversationId = conversationId,
                    kind = binding.kind,
                    refId = refId,
                    enabled = binding.enabled,
                    position = binding.position,
                ),
            )
        }
    }
}

/** 写账本。 */
internal suspend fun BackupExtraWriter.insertLedgers(
    source: List<BackupLedger>,
    conversationIds: Map<Long, Long>,
    messageIds: Map<Long, Long>,
) {
    for (ledger in source) {
        val conversationId = conversationIds[ledger.conversationId]
        if (conversationId != null) {
            insertLedger(
                LedgerEntity(
                    conversationId = conversationId,
                    turnId = ledger.turnId.let { messageIds[it] ?: 0L },
                    phase = ledger.phase,
                    variantMessageId = ledger.variantMessageId?.let { messageIds[it] },
                    schemaVersion = ledger.schemaVersion,
                    ledgerJson = ledger.ledgerJson,
                    digest = ledger.digest,
                    createdAt = ledger.createdAt,
                ),
            )
        }
    }
}

/**
 * 写公开设置。
 *
 * 合并时不改本机已有的键：备份是另一台设备的快照，不该覆盖这台设备上改过的昵称。
 * 覆盖恢复时本机设置已经清空，这里的值直接落库。
 *
 * 指向角色的设置（内置故事标记）要跟着角色 id 重映射：
 * 值还留着旧 id 的话，内置故事入口会指向别的角色，
 * 恢复出来的故事跟入口就脱节了。
 */
internal suspend fun BackupExtraWriter.insertSettings(
    source: List<BackupSetting>,
    mode: RestoreMode,
    characterIds: Map<Long, Long>,
) {
    for (setting in source) {
        val value = settingValueToWrite(setting, characterIds) ?: continue
        val existing = settingValue(setting.key)
        if (mode == RestoreMode.OVERWRITE || existing == null) {
            upsertSetting(SettingEntity(key = setting.key, value = value))
        }
    }
}

/**
 * 这个设置该写什么值。返回 null 表示这条设置不写。
 *
 * 指向角色的设置如果指向的角色不在备份里，就不写：
 * 留一个旧 id 在那儿，它可能正好指向本机另一个角色，比没有更糟。
 */
private fun settingValueToWrite(
    setting: BackupSetting,
    characterIds: Map<Long, Long>,
): String? {
    if (setting.ref != SettingRef.CHARACTER) return setting.value
    val characterId = setting.value?.toLongOrNull()
    return characterId?.let { characterIds[it]?.toString() }
}
