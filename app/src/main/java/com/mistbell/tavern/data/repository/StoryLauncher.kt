package com.mistbell.tavern.data.repository

import com.mistbell.tavern.data.interop.CardJson
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.play.PlayStore
import com.mistbell.tavern.story.BuiltInStories
import com.mistbell.tavern.story.BuiltInStory
import kotlinx.coroutines.flow.first

/** 界面需要的内置故事入口：列出可玩的故事，并在宿主发起时打开对应角色。 */
interface StoryOpener {
    val entries: List<BuiltInStory>

    /** 找回或创建这个内置故事的角色与会话，返回角色 id；会话的绑定只在首次创建时写入。 */
    suspend fun open(key: String): Long
}

/**
 * 宿主内置故事的进入流程。
 *
 * 只有玩家在界面点「开始」时走到这里，才会创建内置角色与会话并写入故事绑定；
 * 普通卡、导入卡与旧会话都不会经过它，也不因此获得规则。
 * 重复进入找回同一个角色与会话，不重复造角色、不重置进度，也不重复写绑定。
 */
class StoryLauncher(
    private val characters: CharacterRepository,
    private val chat: ChatRepository,
    private val play: PlayStore,
    private val settings: SettingsRepository,
    private val transactions: TransactionRunner,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : StoryOpener {
    override val entries: List<BuiltInStory> get() = BuiltInStories.entries

    override suspend fun open(key: String): Long {
        val entry = BuiltInStories.entry(key) ?: error(UNKNOWN_STORY)
        return transactions {
            val remembered = settings.getString(markerKey(key))?.toLongOrNull()
            val existing = remembered?.let { characters.get(it) }
            val characterId = existing?.id ?: createCharacter(entry)
            val conversationId = ensureConversation(characterId, entry)
            entry.definition?.let { definition ->
                play.bindStory(conversationId, definition.binding(), clock())
            }
            characterId
        }
    }

    private suspend fun createCharacter(entry: BuiltInStory): Long {
        val now = clock()
        val id =
            characters.save(
                CharacterEntity(
                    name = entry.card.name,
                    cardJson = CardJson.canonical(entry.card),
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        settings.putString(markerKey(entry.key), id.toString())
        return id
    }

    private suspend fun ensureConversation(
        characterId: Long,
        entry: BuiltInStory,
    ): Long {
        val existing = chat.observeConversations(characterId).first().firstOrNull()
        if (existing != null) return existing.id
        return chat.createConversation(
            characterId = characterId,
            title = entry.title,
            memoryEnabled = settings.memoryEnabledByDefault(),
        )
    }

    private fun markerKey(key: String): String = MARKER_PREFIX + key

    companion object {
        private const val UNKNOWN_STORY = "没有这个内置故事"

        const val MARKER_PREFIX = "builtin_story."

        /**
         * 这个设置是不是指向内置故事对应的角色。
         *
         * 备份恢复时角色 id 会重映射，指向角色的设置要跟着换，
         * 不然内置故事入口会指向别的角色。备份层靠这个判断值的语义。
         */
        fun isCharacterMarker(key: String): Boolean = key.startsWith(MARKER_PREFIX)
    }
}
