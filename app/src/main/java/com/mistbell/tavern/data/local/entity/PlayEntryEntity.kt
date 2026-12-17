package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 一条玩法记录：状态单元格或一次判定。
 *
 * 放同一张表，是为了数据库只多一个访问口。kind 区分两者。
 * schema_version 先写 1。旧会话没有行，读的时候用各键的默认值。
 * pending_prompt 只对判定有意义：1 表示下一轮成功落库前还要叙述一次。升级上来的旧判定是 0，不再注入。
 */
@Entity(
    tableName = "play_entries",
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
data class PlayEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "conversation_id") val conversationId: Long,
    val kind: String,
    val path: String,
    @ColumnInfo(name = "value_text") val valueText: String,
    val writer: String,
    val reason: String,
    @ColumnInfo(name = "turn_id") val turnId: Long,
    val locked: Boolean,
    val retired: Boolean,
    val roll: Int,
    val difficulty: Int,
    val modifier: Int,
    val success: Boolean,
    @ColumnInfo(name = "schema_version") val schemaVersion: Int,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "pending_prompt", defaultValue = "0") val pendingPrompt: Boolean = false,
    /** 锚定的消息节点；空表示会话根，迁移上来的旧行都为空。 */
    @ColumnInfo(name = "anchor_message_id") val anchorMessageId: Long? = null,
)
