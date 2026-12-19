package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity

/**
 * 恢复时写故事主体的端口。
 *
 * 每个写入都返回新行的 id：恢复要按新 id 重连消息树、活跃分支和事实的来源。
 */
interface BackupWriter {
    suspend fun insertCharacter(entity: CharacterEntity): Long

    suspend fun insertWorldBook(entity: WorldBookEntity): Long

    suspend fun insertConversation(entity: ConversationEntity): Long

    suspend fun insertMessage(entity: MessageEntity): Long

    /** 把这句接回消息树。 */
    suspend fun setMessageParent(
        id: Long,
        parentId: Long?,
    )

    /** 把会话当前走到的那一句设回去，也就是活跃分支的末端。 */
    suspend fun setConversationLeaf(
        id: Long,
        leafId: Long,
        updatedAt: Long,
    )

    suspend fun insertMemory(entity: MemoryEntity): Long

    suspend fun insertPlayEntry(entity: PlayEntryEntity): Long

    suspend fun bindStory(entity: StoryBindingEntity): Long
}
