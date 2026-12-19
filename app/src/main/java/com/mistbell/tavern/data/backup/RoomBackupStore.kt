package com.mistbell.tavern.data.backup

import kotlinx.coroutines.flow.first

/**
 * 真的从库里读表，整理成一份备份形状。
 *
 * 会话、消息、事实、玩法与场景绑定都从角色或会话出发读：
 * 这些行一定挂在某个角色或会话下面（外键不允许孤立行），
 * 不用为每张表再加一条整表查询。
 */
class RoomBackupStore(
    private val tables: BackupTables,
) : BackupStore {
    override suspend fun snapshot(): BackupPayload {
        val characters = tables.characters.observeAll().first()
        val conversations = characters.flatMap { tables.conversations.observeByCharacter(it.id).first() }
        val messages = conversations.flatMap { tables.messages.listByConversation(it.id) }
        val memories = conversations.flatMap { tables.memories.listByConversation(it.id) }
        val plays = conversations.flatMap { tables.play.list(it.id) }
        val stories = conversations.mapNotNull { tables.play.storyBinding(it.id) }
        return BackupPayload(
            characters = characters.map { it.toBackup() },
            worldBooks = tables.worldBooks.listAll().map { it.toBackup() },
            conversations = conversations.map { it.toBackup() },
            messages = messages.map { it.toBackup() },
            memories = memories.map { it.toBackup() },
            playEntries = plays.map { it.toBackup() },
            storyBindings = stories.map { it.toBackup() },
            bindings = tables.bindings.listAll().map { it.toBackup() },
            ledgers = tables.ledgers.listAll().map { it.toBackup() },
            settings = tables.settings.listAll().map { it.toBackup() },
        )
    }
}
