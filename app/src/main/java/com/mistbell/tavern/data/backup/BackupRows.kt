package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.avatar.StagedPortrait
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity

/**
 * 写角色。跟本机已有角色重名的才改名，本机已有的角色一个字都不动。
 *
 * 这一组函数负责把备份里的角色、世界书、会话与消息写回去。
 * 写进去的行一律是新行：来源 id 只在本机有意义，插到本机可能要跟已有的行撞号。
 * 所以每个方法都回一份「来源 id 到新 id」的映射，后面的引用靠它重连。
 *
 * 返回来源 id 到新 id 的映射。
 */
internal suspend fun BackupWriter.insertCharacters(
    source: List<BackupCharacter>,
    staged: Map<String, StagedPortrait>,
    localNames: Set<String>,
): Map<Long, Long> {
    val ids = mutableMapOf<Long, Long>()
    val used = mutableSetOf<String>()
    for (character in source) {
        val name = resolveName(character.name, localNames, used)
        val id =
            insertCharacter(
                CharacterEntity(
                    name = name,
                    cardJson = character.cardJson,
                    createdAt = character.createdAt,
                    updatedAt = character.updatedAt,
                    portraitKey = character.portraitKey?.let { staged[it]?.key },
                ),
            )
        ids[character.id] = id
        used += name
    }
    return ids
}

/** 写世界书。角色不在备份里的那本不写：没有主人的书没有意义。 */
internal suspend fun BackupWriter.insertWorldBooks(
    source: List<BackupWorldBook>,
    characterIds: Map<Long, Long>,
): Map<Long, Long> {
    val ids = mutableMapOf<Long, Long>()
    for (book in source) {
        val characterId = book.characterId?.let { characterIds[it] }
        if (book.characterId == null || characterId != null) {
            val id =
                insertWorldBook(
                    WorldBookEntity(
                        characterId = characterId,
                        bookJson = book.bookJson,
                        createdAt = book.createdAt,
                        updatedAt = book.updatedAt,
                    ),
                )
            ids[book.id] = id
        }
    }
    return ids
}

/** 写会话。角色不在备份里的会话不写。 */
internal suspend fun BackupWriter.insertConversations(
    source: List<BackupConversation>,
    characterIds: Map<Long, Long>,
): Map<Long, Long> {
    val ids = mutableMapOf<Long, Long>()
    for (conversation in source) {
        val characterId = characterIds[conversation.characterId]
        if (characterId != null) {
            val id =
                insertConversation(
                    ConversationEntity(
                        characterId = characterId,
                        title = conversation.title,
                        createdAt = conversation.createdAt,
                        updatedAt = conversation.updatedAt,
                        memoryEnabled = conversation.memoryEnabled,
                        playEnabled = conversation.playEnabled,
                    ),
                )
            ids[conversation.id] = id
        }
    }
    return ids
}

/** 写消息。先不接上一句，等所有消息都插完再统一连。 */
internal suspend fun BackupWriter.insertMessages(
    source: List<BackupMessage>,
    conversationIds: Map<Long, Long>,
): Map<Long, Long> {
    val ids = mutableMapOf<Long, Long>()
    for (message in source) {
        val conversationId = conversationIds[message.conversationId]
        if (conversationId != null) {
            val id =
                insertMessage(
                    MessageEntity(
                        conversationId = conversationId,
                        role = message.role,
                        content = message.content,
                        traceJson = message.traceJson,
                        createdAt = message.createdAt,
                    ),
                )
            ids[message.id] = id
        }
    }
    return ids
}

/** 把消息接回消息树。父消息不在备份里的那句留作会话开头。 */
internal suspend fun BackupWriter.linkParents(
    source: List<BackupMessage>,
    messageIds: Map<Long, Long>,
) {
    for (message in source) {
        val id = messageIds[message.id]
        val parentId = message.parentId?.let { messageIds[it] }
        if (id != null && parentId != null) {
            setMessageParent(id, parentId)
        }
    }
}

/**
 * 恢复会话当前走到哪一句。
 *
 * 这一句就是活跃分支的末端：不设它，界面会退回显示整棵树，
 * 玩家会以为自己的分支选择丢了。
 */
internal suspend fun BackupWriter.restoreLeaves(
    source: List<BackupConversation>,
    conversationIds: Map<Long, Long>,
    messageIds: Map<Long, Long>,
) {
    for (conversation in source) {
        val conversationId = conversationIds[conversation.id]
        val leafId = conversation.activeLeafMessageId?.let { messageIds[it] }
        if (conversationId != null && leafId != null) {
            setConversationLeaf(conversationId, leafId, conversation.updatedAt)
        }
    }
}

/**
 * 取一个没被占用的名字。
 *
 * 只有跟**本机已有角色**重名才改名。备份内部本来就重名的角色保持原名：
 * `characters.name` 没有唯一约束，源库允许重名，那是这份故事本来的样子，
 * 恢复时替它加个「（备份 1）」反而把作者摆好的两份角色混成一份。
 *
 * [used] 是这次恢复已经用掉的名字：改名时后缀不能撞上它们。
 */
internal fun resolveName(
    desired: String,
    localNames: Set<String>,
    used: Set<String>,
): String {
    val base = desired.ifBlank { UNNAMED }
    if (base !in localNames) return base
    var index = 1
    while (suffixTaken(base, index, localNames, used)) index += 1
    return base + SUFFIX_PREFIX + index + SUFFIX_END
}

/** 这个后缀的名字是不是已经被占了。 */
private fun suffixTaken(
    base: String,
    index: Int,
    localNames: Set<String>,
    used: Set<String>,
): Boolean {
    val name = base + SUFFIX_PREFIX + index + SUFFIX_END
    return name in localNames || name in used
}

private const val UNNAMED = "未命名角色"
private const val SUFFIX_PREFIX = "（备份 "
private const val SUFFIX_END = "）"
