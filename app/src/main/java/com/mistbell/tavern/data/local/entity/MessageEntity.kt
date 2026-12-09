package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 消息表。
 *
 * trace_json 存这次回复的注入溯源快照：提示词由哪几段拼起来、每段来自哪里。
 * 存下来是因为上下文被截断之后，用户还能回看当时到底喂了什么给模型。
 *
 * parent_id 不设外键：SQLite 的 ALTER TABLE 加不了外键，迁移后的表结构必须和新建库一致。
 * 空值表示这条是会话的第一句。
 */
@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["conversation_id"])],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "conversation_id") val conversationId: Long,
    val role: String,
    val content: String,
    @ColumnInfo(name = "trace_json") val traceJson: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "parent_id") val parentId: Long? = null,
)
