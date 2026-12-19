package com.mistbell.tavern.data.backup

import kotlinx.serialization.Serializable

/**
 * 备份里的数据形状。
 *
 * 为什么不直接导 Room 的表：
 * - 表结构随版本变（加列、改名），备份格式要有自己的版本号，不能跟着表走；
 * - 来源 id 只在原设备上有意义，形状里保留它是为了恢复时重映射引用；
 * - 立绘是二进制，单独放 ZIP，不进 JSON。
 *
 * 每个形状里的 id 都是**来源 id**。恢复时按新插入的行重新映射，
 * 见 [BackupRestorer]。
 */
@Serializable
data class BackupPayload(
    val characters: List<BackupCharacter> = emptyList(),
    val worldBooks: List<BackupWorldBook> = emptyList(),
    val conversations: List<BackupConversation> = emptyList(),
    val messages: List<BackupMessage> = emptyList(),
    val memories: List<BackupMemory> = emptyList(),
    val playEntries: List<BackupPlayEntry> = emptyList(),
    val storyBindings: List<BackupStoryBinding> = emptyList(),
    val bindings: List<BackupBinding> = emptyList(),
    val ledgers: List<BackupLedger> = emptyList(),
    val settings: List<BackupSetting> = emptyList(),
)

/** 一张角色卡。立绘本体在 ZIP 的 avatars/ 下，这里只记文件名。 */
@Serializable
data class BackupCharacter(
    val id: Long,
    val name: String,
    val cardJson: String,
    val createdAt: Long,
    val updatedAt: Long,
    val portraitKey: String? = null,
)

/** 一本世界书。characterId 为空表示独立世界书。 */
@Serializable
data class BackupWorldBook(
    val id: Long,
    val characterId: Long? = null,
    val bookJson: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** 一次会话。activeLeafMessageId 是当前走到的那条消息，也就是活跃分支的末端。 */
@Serializable
data class BackupConversation(
    val id: Long,
    val characterId: Long,
    val title: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val activeLeafMessageId: Long? = null,
    val memoryEnabled: Boolean? = null,
    val playEnabled: Boolean = false,
)

/** 一条消息。parentId 为空表示这句是会话的第一句；非空就是消息树上的上一句。 */
@Serializable
data class BackupMessage(
    val id: Long,
    val conversationId: Long,
    val role: String,
    val content: String,
    val traceJson: String? = null,
    val createdAt: Long,
    val parentId: Long? = null,
)

/** 一条会话事实。status 里带 locked 表示玩家锁过它，锁要跟着一起恢复。 */
@Serializable
data class BackupMemory(
    val id: Long,
    val conversationId: Long,
    val subject: String,
    val relation: String,
    val objectText: String,
    val memoryType: String,
    val status: String,
    val sourceMessageId: Long? = null,
    val rawText: String,
    val importance: Double,
    val createdAt: Long,
    val updatedAt: Long,
)

/** 一条玩法记录：状态单元格或一次判定。pendingPrompt 表示还有结果没叙述。 */
@Serializable
data class BackupPlayEntry(
    val id: Long,
    val conversationId: Long,
    val kind: String,
    val path: String,
    val valueText: String,
    val writer: String,
    val reason: String,
    val turnId: Long,
    val locked: Boolean,
    val retired: Boolean,
    val roll: Int,
    val difficulty: Int,
    val modifier: Int,
    val success: Boolean,
    val schemaVersion: Int,
    val updatedAt: Long,
    val pendingPrompt: Boolean = false,
    val anchorMessageId: Long? = null,
)

/** 会话对内置故事的显式绑定。场景与版本就靠它固定。 */
@Serializable
data class BackupStoryBinding(
    val conversationId: Long,
    val storyId: String,
    val storyVersion: Int,
    val storyDigest: String,
    val createdAt: Long,
)

/** 会话绑了哪一份资料。refId 指向世界书。 */
@Serializable
data class BackupBinding(
    val id: Long,
    val conversationId: Long,
    val kind: String,
    val refId: Long,
    val enabled: Boolean,
    val position: Int,
)

/** 一次模型调用的账本。 */
@Serializable
data class BackupLedger(
    val id: Long,
    val conversationId: Long,
    val turnId: Long,
    val phase: String,
    val variantMessageId: Long? = null,
    val schemaVersion: Int,
    val ledgerJson: String,
    val digest: String,
    val createdAt: Long,
)

/** 一条公开设置。API key 不在库里，也就不可能进备份。 */
@Serializable
data class BackupSetting(
    val key: String,
    val value: String? = null,
    /** 值的语义。指向角色的设置恢复时要跟着角色 id 重映射。 */
    val ref: SettingRef = SettingRef.TEXT,
)

/**
 * 设置值的语义。
 *
 * 备份格式自己说清值的含义，恢复时就不用靠键名去猜。
 */
@Serializable
enum class SettingRef {
    /** 普通文本，原样带走。 */
    TEXT,

    /** 值是角色 id，恢复时按新 id 重映射。 */
    CHARACTER,
}

/**
 * 备份清单。
 *
 * 摘要用来看文件有没有坏：数据段和每张立绘各记一份 SHA-256，
 * 读回来对不上就当损坏，不往库里写任何东西。
 */
@Serializable
data class BackupManifest(
    val formatVersion: Int,
    val exportedAt: Long,
    val appVersion: String,
    val dataSha256: String,
    val avatars: List<BackupAvatarEntry> = emptyList(),
)

/** 备份里的一张立绘：ZIP 内的条目名与它的摘要。 */
@Serializable
data class BackupAvatarEntry(
    val name: String,
    val sha256: String,
)
