package com.mistbell.tavern.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 会话绑了哪一份资料。
 *
 * 绑的是世界书那一行的 id，不是内容快照：改书之后，下一次装配读到的是当前内容。
 * 新建会话时抄来的是「绑哪一本」，不是把条目复制一份。
 */
@Entity(
    tableName = "bindings",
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
        Index(value = ["conversation_id", "kind"]),
    ],
)
data class BindingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "conversation_id") val conversationId: Long,
    val kind: String,
    @ColumnInfo(name = "ref_id") val refId: Long,
    val enabled: Boolean,
    val position: Int,
)
