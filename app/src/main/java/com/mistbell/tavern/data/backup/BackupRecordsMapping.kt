package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.repository.StoryLauncher

/**
 * 玩法、绑定与设置的行怎么变成备份里的形状。
 */

internal fun PlayEntryEntity.toBackup(): BackupPlayEntry =
    BackupPlayEntry(
        id = id,
        conversationId = conversationId,
        kind = kind,
        path = path,
        valueText = valueText,
        writer = writer,
        reason = reason,
        turnId = turnId,
        locked = locked,
        retired = retired,
        roll = roll,
        difficulty = difficulty,
        modifier = modifier,
        success = success,
        schemaVersion = schemaVersion,
        updatedAt = updatedAt,
        pendingPrompt = pendingPrompt,
        anchorMessageId = anchorMessageId,
    )

internal fun StoryBindingEntity.toBackup(): BackupStoryBinding =
    BackupStoryBinding(
        conversationId = conversationId,
        storyId = storyId,
        storyVersion = storyVersion,
        storyDigest = storyDigest,
        createdAt = createdAt,
    )

internal fun BindingEntity.toBackup(): BackupBinding =
    BackupBinding(
        id = id,
        conversationId = conversationId,
        kind = kind,
        refId = refId,
        enabled = enabled,
        position = position,
    )

internal fun LedgerEntity.toBackup(): BackupLedger =
    BackupLedger(
        id = id,
        conversationId = conversationId,
        turnId = turnId,
        phase = phase,
        variantMessageId = variantMessageId,
        schemaVersion = schemaVersion,
        ledgerJson = ledgerJson,
        digest = digest,
        createdAt = createdAt,
    )

/**
 * 设置行的备份形状。
 *
 * 值的语义要标出来：内置故事标记存的是角色 id，恢复时它得跟着角色重映射，
 * 光看键名去猜，早晚猜错。
 */
internal fun SettingEntity.toBackup(): BackupSetting =
    BackupSetting(
        key = key,
        value = value,
        ref = if (StoryLauncher.isCharacterMarker(key)) SettingRef.CHARACTER else SettingRef.TEXT,
    )
