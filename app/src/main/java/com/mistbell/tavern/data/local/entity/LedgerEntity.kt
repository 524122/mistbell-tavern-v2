package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 一次模型调用的账本。
 *
 * 历史正文不抄进 ledger_json，只留消息 id 和摘要。删会话时账本一起走。
 * turn_id 是触发这次调用的用户消息。variant 留给同一回合的另一条回复，M3 先记当前回复。
 */
@Entity(
    tableName = "ledgers",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["conversation_id"]),
        Index(value = ["turn_id", "phase"]),
    ],
)
data class LedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "conversation_id") val conversationId: Long,
    @ColumnInfo(name = "turn_id") val turnId: Long,
    val phase: String,
    @ColumnInfo(name = "variant_message_id") val variantMessageId: Long? = null,
    @ColumnInfo(name = "schema_version") val schemaVersion: Int,
    @ColumnInfo(name = "ledger_json") val ledgerJson: String,
    val digest: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)
