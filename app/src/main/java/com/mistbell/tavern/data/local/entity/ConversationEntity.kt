package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 会话表：一次角色扮演对应一条。
 *
 * 删角色时级联删掉会话与消息，所以外键带 onDelete = CASCADE。
 *
 * active_leaf_message_id 是当前走到的那条消息。parent 链从它往回就是提示词用的历史。
 * memory_enabled 为空表示升级前的旧会话：不打开记忆，避免把空块塞进已经在用的对话。
 * play_enabled 为 0 是普通聊天。关着时界面不画 HUD，提示词也不带状态和判定。
 */
@Entity(
    tableName = "conversations",
    foreignKeys = [
        ForeignKey(
            entity = CharacterEntity::class,
            parentColumns = ["id"],
            childColumns = ["character_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["character_id"])],
)
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "character_id") val characterId: Long,
    val title: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "active_leaf_message_id") val activeLeafMessageId: Long? = null,
    @ColumnInfo(name = "memory_enabled") val memoryEnabled: Boolean? = null,
    @ColumnInfo(name = "play_enabled", defaultValue = "0") val playEnabled: Boolean = false,
)
