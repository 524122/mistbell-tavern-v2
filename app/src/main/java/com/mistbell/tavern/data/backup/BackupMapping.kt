package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity

/**
 * 库里的行怎么变成备份里的形状。
 *
 * 只做字段搬运，不做取舍：要带什么、不带什么由备份格式自己定。
 */

internal fun CharacterEntity.toBackup(): BackupCharacter =
    BackupCharacter(
        id = id,
        name = name,
        cardJson = cardJson,
        createdAt = createdAt,
        updatedAt = updatedAt,
        portraitKey = portraitKey,
    )

internal fun WorldBookEntity.toBackup(): BackupWorldBook =
    BackupWorldBook(
        id = id,
        characterId = characterId,
        bookJson = bookJson,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

internal fun ConversationEntity.toBackup(): BackupConversation =
    BackupConversation(
        id = id,
        characterId = characterId,
        title = title,
        createdAt = createdAt,
        updatedAt = updatedAt,
        activeLeafMessageId = activeLeafMessageId,
        memoryEnabled = memoryEnabled,
        playEnabled = playEnabled,
    )

internal fun MessageEntity.toBackup(): BackupMessage =
    BackupMessage(
        id = id,
        conversationId = conversationId,
        role = role,
        content = content,
        traceJson = traceJson,
        createdAt = createdAt,
        parentId = parentId,
    )

internal fun MemoryEntity.toBackup(): BackupMemory =
    BackupMemory(
        id = id,
        conversationId = conversationId,
        subject = subject,
        relation = relation,
        objectText = objectText,
        memoryType = memoryType,
        status = status,
        sourceMessageId = sourceMessageId,
        rawText = rawText,
        importance = importance,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
