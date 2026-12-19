package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.local.entity.BindingEntity
import com.mistbell.tavern.data.local.entity.CharacterEntity
import com.mistbell.tavern.data.local.entity.ConversationEntity
import com.mistbell.tavern.data.local.entity.LedgerEntity
import com.mistbell.tavern.data.local.entity.MemoryEntity
import com.mistbell.tavern.data.local.entity.MessageEntity
import com.mistbell.tavern.data.local.entity.PlayEntryEntity
import com.mistbell.tavern.data.local.entity.ProviderEntity
import com.mistbell.tavern.data.local.entity.SettingEntity
import com.mistbell.tavern.data.local.entity.StoryBindingEntity
import com.mistbell.tavern.data.local.entity.WorldBookEntity

/**
 * 假库。备份的三个假实现共用这一份数据。
 */
internal class FakeBackupData {
    val characters = mutableListOf<CharacterEntity>()
    val worldBooks = mutableListOf<WorldBookEntity>()
    val conversations = mutableListOf<ConversationEntity>()
    val messages = mutableListOf<MessageEntity>()
    val memories = mutableListOf<MemoryEntity>()
    val playEntries = mutableListOf<PlayEntryEntity>()
    val storyBindings = mutableListOf<StoryBindingEntity>()
    val bindings = mutableListOf<BindingEntity>()
    val ledgers = mutableListOf<LedgerEntity>()
    val settings = mutableListOf<SettingEntity>()

    /** 提供商配置不进备份。这一行只用来断言备份里没有它。 */
    val providerRow =
        ProviderEntity(
            name = "本地",
            baseUrl = "http://192.168.1.10:11434/v1",
            model = "qwen",
            createdAt = 1L,
        )

    private var nextId = 1L

    fun newId(): Long = nextId++

    /** 记一份当前状态，用来模拟事务回滚。 */
    fun snapshotState(): FakeBackupState =
        FakeBackupState(
            characters = characters.toList(),
            worldBooks = worldBooks.toList(),
            conversations = conversations.toList(),
            messages = messages.toList(),
            memories = memories.toList(),
            playEntries = playEntries.toList(),
            storyBindings = storyBindings.toList(),
            bindings = bindings.toList(),
            ledgers = ledgers.toList(),
            settings = settings.toList(),
        )

    /** 回到某一份状态。事务失败时用它把半截写入撤掉。 */
    fun restoreState(state: FakeBackupState) {
        characters.clear()
        characters += state.characters
        worldBooks.clear()
        worldBooks += state.worldBooks
        conversations.clear()
        conversations += state.conversations
        messages.clear()
        messages += state.messages
        memories.clear()
        memories += state.memories
        playEntries.clear()
        playEntries += state.playEntries
        storyBindings.clear()
        storyBindings += state.storyBindings
        bindings.clear()
        bindings += state.bindings
        ledgers.clear()
        ledgers += state.ledgers
        settings.clear()
        settings += state.settings
    }
}

/** 假库的一份状态。 */
internal data class FakeBackupState(
    val characters: List<CharacterEntity>,
    val worldBooks: List<WorldBookEntity>,
    val conversations: List<ConversationEntity>,
    val messages: List<MessageEntity>,
    val memories: List<MemoryEntity>,
    val playEntries: List<PlayEntryEntity>,
    val storyBindings: List<StoryBindingEntity>,
    val bindings: List<BindingEntity>,
    val ledgers: List<LedgerEntity>,
    val settings: List<SettingEntity>,
)

/**
 * 假读取端口：把假库照实读成备份形状。
 */
internal class FakeBackupStore(
    private val data: FakeBackupData,
) : BackupStore {
    override suspend fun snapshot(): BackupPayload =
        BackupPayload(
            characters = data.characters.map { it.toBackup() },
            worldBooks = data.worldBooks.map { it.toBackup() },
            conversations = data.conversations.map { it.toBackup() },
            messages = data.messages.map { it.toBackup() },
            memories = data.memories.map { it.toBackup() },
            playEntries = data.playEntries.map { it.toBackup() },
            storyBindings = data.storyBindings.map { it.toBackup() },
            bindings = data.bindings.map { it.toBackup() },
            ledgers = data.ledgers.map { it.toBackup() },
            settings = data.settings.map { it.toBackup() },
        )
}
