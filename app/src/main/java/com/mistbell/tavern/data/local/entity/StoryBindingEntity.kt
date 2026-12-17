package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * 会话对内置故事的显式绑定。
 *
 * 只有宿主发起的流程会写这一行；普通卡与旧会话没有。绑定固定版本与摘要，升级不硬套新定义。
 */
@Entity(
    tableName = "story_bindings",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class StoryBindingEntity(
    @PrimaryKey @ColumnInfo(name = "conversation_id") val conversationId: Long,
    @ColumnInfo(name = "story_id") val storyId: String,
    @ColumnInfo(name = "story_version") val storyVersion: Int,
    @ColumnInfo(name = "story_digest") val storyDigest: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)
