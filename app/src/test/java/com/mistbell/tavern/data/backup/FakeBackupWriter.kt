package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity

/**
 * 假写入端口。
 *
 * [failOn] 让某一种写入抛错，用来测事务回滚：真机上 Room 会撤销未提交的写入，
 * 这里由假事务自己撤。
 */
internal class FakeBackupWriter(
    private val data: FakeBackupData,
    private val failOn: String? = null,
) : BackupWriter {
    override suspend fun insertCharacter(entity: CharacterEntity): Long {
        maybeFail("character")
        val id = data.newId()
        data.characters += entity.copy(id = id)
        return id
    }

    override suspend fun insertWorldBook(entity: WorldBookEntity): Long {
        maybeFail("world_book")
        val id = data.newId()
        data.worldBooks += entity.copy(id = id)
        return id
    }

    override suspend fun insertConversation(entity: ConversationEntity): Long {
        maybeFail("conversation")
        val id = data.newId()
        data.conversations += entity.copy(id = id)
        return id
    }

    override suspend fun insertMessage(entity: MessageEntity): Long {
        maybeFail("message")
        val id = data.newId()
        data.messages += entity.copy(id = id)
        return id
    }

    override suspend fun setMessageParent(
        id: Long,
        parentId: Long?,
    ) {
        val row = data.messages.firstOrNull { it.id == id } ?: return
        data.messages[data.messages.indexOf(row)] = row.copy(parentId = parentId)
    }

    override suspend fun setConversationLeaf(
        id: Long,
        leafId: Long,
        updatedAt: Long,
    ) {
        val row = data.conversations.firstOrNull { it.id == id } ?: return
        data.conversations[data.conversations.indexOf(row)] =
            row.copy(activeLeafMessageId = leafId, updatedAt = updatedAt)
    }

    override suspend fun insertMemory(entity: MemoryEntity): Long {
        maybeFail("memory")
        val id = data.newId()
        data.memories += entity.copy(id = id)
        return id
    }

    override suspend fun insertPlayEntry(entity: PlayEntryEntity): Long {
        maybeFail("play")
        val id = data.newId()
        data.playEntries += entity.copy(id = id)
        return id
    }

    override suspend fun bindStory(entity: StoryBindingEntity): Long {
        maybeFail("story")
        data.storyBindings += entity
        return 1L
    }

    private fun maybeFail(kind: String) {
        if (failOn == kind) throw IllegalStateException("假的写入失败：" + kind)
    }
}
