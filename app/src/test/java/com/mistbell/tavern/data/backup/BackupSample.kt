package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity

/**
 * 一份样例故事：带分支、锁定的事实和待叙述的判定。
 *
 * 消息 2 与消息 3 都是消息 1 的下一句，也就是同一个选择点上的两条路。
 */
internal fun sampleData(): FakeBackupData {
    val data = FakeBackupData()
    seedCharacter(data)
    seedWorldBook(data)
    seedConversation(data)
    seedMessages(data)
    seedMemory(data)
    seedPlay(data)
    seedBindings(data)
    seedLedger(data)
    seedSettings(data)
    return data
}

/** 样例故事读出来的备份形状。 */
internal suspend fun samplePayload(): BackupPayload = FakeBackupStore(sampleData()).snapshot()

private fun seedCharacter(data: FakeBackupData) {
    data.characters +=
        CharacterEntity(
            id = 1,
            name = "林岚",
            cardJson = "{}",
            createdAt = 1L,
            updatedAt = 1L,
            portraitKey = "p1",
        )
}

private fun seedWorldBook(data: FakeBackupData) {
    data.worldBooks +=
        WorldBookEntity(
            id = 10,
            characterId = 1,
            bookJson = "{}",
            createdAt = 1L,
            updatedAt = 1L,
        )
}

private fun seedConversation(data: FakeBackupData) {
    data.conversations +=
        ConversationEntity(
            id = 20,
            characterId = 1,
            title = "雨夜书店",
            createdAt = 1L,
            updatedAt = 2L,
            activeLeafMessageId = 3,
            memoryEnabled = true,
            playEnabled = true,
        )
}

private fun seedMessages(data: FakeBackupData) {
    data.messages +=
        MessageEntity(
            id = 1,
            conversationId = 20,
            role = "user",
            content = "翻看旧账本",
            createdAt = 1L,
        )
    data.messages +=
        MessageEntity(
            id = 2,
            conversationId = 20,
            role = "assistant",
            content = "账本上写着钟声",
            createdAt = 2L,
            parentId = 1,
        )
    data.messages +=
        MessageEntity(
            id = 3,
            conversationId = 20,
            role = "assistant",
            content = "后门外的岔路",
            createdAt = 3L,
            parentId = 1,
        )
}

private fun seedMemory(data: FakeBackupData) {
    data.memories +=
        MemoryEntity(
            id = 30,
            conversationId = 20,
            subject = "钟声",
            relation = "在",
            objectText = "森林",
            memoryType = "fact",
            status = "locked",
            sourceMessageId = 2,
            rawText = "账本上写着钟声",
            importance = 0.5,
            createdAt = 1L,
            updatedAt = 1L,
        )
}

/** 玩法记录：判定、玩家写入的状态单元格，以及「已经叙述过」的确认。 */
private fun seedPlay(data: FakeBackupData) {
    seedPendingCheck(data)
    seedPlayerCell(data)
    seedNarratedCheck(data)
    seedAck(data)
}

/** 还在等叙述的判定：turn_id 是消息 id。 */
private fun seedPendingCheck(data: FakeBackupData) {
    data.playEntries +=
        PlayEntryEntity(
            id = 40,
            conversationId = 20,
            kind = "check",
            path = "forest.spot",
            valueText = "辨认足迹",
            writer = "host",
            reason = "行动",
            turnId = 2,
            locked = false,
            retired = false,
            roll = 7,
            difficulty = 5,
            modifier = 0,
            success = true,
            schemaVersion = 1,
            updatedAt = 2L,
            pendingPrompt = true,
            anchorMessageId = 2,
        )
}

/** 玩家写入的状态单元格：turn_id 记的是时间戳，不是消息 id。 */
private fun seedPlayerCell(data: FakeBackupData) {
    data.playEntries +=
        PlayEntryEntity(
            id = 41,
            conversationId = 20,
            kind = "cell",
            path = "forest.spot",
            valueText = "看见了足迹",
            writer = "PLAYER",
            reason = "玩家写入",
            turnId = 1_700_000_000_000L,
            locked = false,
            retired = false,
            roll = 0,
            difficulty = 0,
            modifier = 0,
            success = false,
            schemaVersion = 1,
            updatedAt = 3L,
            pendingPrompt = false,
            anchorMessageId = 3,
        )
}

/** 已经叙述过的判定：pending_prompt 是 0。 */
private fun seedNarratedCheck(data: FakeBackupData) {
    data.playEntries +=
        PlayEntryEntity(
            id = 42,
            conversationId = 20,
            kind = "check",
            path = "store.shelf",
            valueText = "翻到旧账",
            writer = "host",
            reason = "行动",
            turnId = 2,
            locked = false,
            retired = false,
            roll = 3,
            difficulty = 5,
            modifier = 0,
            success = false,
            schemaVersion = 1,
            updatedAt = 2L,
            pendingPrompt = false,
            anchorMessageId = 2,
        )
}

/** 确认行：path 存的是上面那条判定的 id（42）。 */
private fun seedAck(data: FakeBackupData) {
    data.playEntries +=
        PlayEntryEntity(
            id = 43,
            conversationId = 20,
            kind = "ack",
            path = "42",
            valueText = "",
            writer = "",
            reason = "",
            turnId = 3,
            locked = false,
            retired = false,
            roll = 0,
            difficulty = 0,
            modifier = 0,
            success = false,
            schemaVersion = 1,
            updatedAt = 3L,
            pendingPrompt = false,
            anchorMessageId = 3,
        )
}

private fun seedBindings(data: FakeBackupData) {
    data.storyBindings +=
        StoryBindingEntity(
            conversationId = 20,
            storyId = "bookstore",
            storyVersion = 1,
            storyDigest = "d",
            createdAt = 1L,
        )
    data.bindings +=
        BindingEntity(
            id = 50,
            conversationId = 20,
            kind = "world_book",
            refId = 10,
            enabled = true,
            position = 0,
        )
}

private fun seedLedger(data: FakeBackupData) {
    data.ledgers +=
        LedgerEntity(
            id = 60,
            conversationId = 20,
            turnId = 2,
            phase = "narration",
            schemaVersion = 1,
            ledgerJson = "{}",
            digest = "d",
            createdAt = 2L,
        )
}

/** 设置：昵称与内置故事标记。标记的值是角色 id。 */
private fun seedSettings(data: FakeBackupData) {
    data.settings += SettingEntity(key = "user_name", value = "旅人")
    data.settings += SettingEntity(key = "builtin_story.rainy_bookstore", value = "1")
}
