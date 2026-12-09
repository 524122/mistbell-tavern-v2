package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 一条会话事实。
 *
 * 状态用字符串（active / superseded / locked），选择器只看还有效的。
 * 重要度先存着，选择不按它排序：旧评测里按重要度排过，命中并没有更好。
 */
@Entity(
    tableName = "memories",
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
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "conversation_id") val conversationId: Long,
    val subject: String,
    val relation: String,
    @ColumnInfo(name = "object_text") val objectText: String,
    @ColumnInfo(name = "memory_type") val memoryType: String,
    val status: String,
    @ColumnInfo(name = "source_message_id") val sourceMessageId: Long? = null,
    @ColumnInfo(name = "raw_text") val rawText: String,
    val importance: Double,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)
