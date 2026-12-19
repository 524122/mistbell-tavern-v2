package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity

/**
 * 真的往库里写故事主体。
 *
 * 写进去的行都是新行：来源 id 只在原设备上有意义，插到本机可能撞号。
 */
class RoomBackupWriter(
    private val tables: BackupTables,
) : BackupWriter {
    override suspend fun insertCharacter(entity: CharacterEntity): Long = tables.characters.upsert(entity)

    override suspend fun insertWorldBook(entity: WorldBookEntity): Long = tables.worldBooks.upsert(entity)

    override suspend fun insertConversation(entity: ConversationEntity): Long = tables.conversations.upsert(entity)

    override suspend fun insertMessage(entity: MessageEntity): Long = tables.messages.insert(entity)

    override suspend fun setMessageParent(
        id: Long,
        parentId: Long?,
    ) {
        tables.messages.updateParent(id, parentId)
    }

    override suspend fun setConversationLeaf(
        id: Long,
        leafId: Long,
        updatedAt: Long,
    ) {
        tables.conversations.setLeaf(id, leafId, updatedAt)
    }

    override suspend fun insertMemory(entity: MemoryEntity): Long = tables.memories.insert(entity)

    override suspend fun insertPlayEntry(entity: PlayEntryEntity): Long = tables.play.insert(entity)

    override suspend fun bindStory(entity: StoryBindingEntity): Long = tables.play.bindStory(entity)
}
