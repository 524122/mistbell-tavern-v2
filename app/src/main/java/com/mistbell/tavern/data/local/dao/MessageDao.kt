package com.mistbell.tavern.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.mistbell.tavern.data.local.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY created_at ASC, id ASC")
    fun observeByConversation(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY created_at ASC, id ASC")
    suspend fun listByConversation(conversationId: Long): List<MessageEntity>

    /**
     * 这条会话里有没有消息。不读正文，也不读溯源。
     *
     * 打开很长的旧对话时，开场白只需要知道「已经开始了」。
     * 整表查询会把每条消息的 trace_json 都读出来。
     */
    @Query("SELECT EXISTS(SELECT 1 FROM messages WHERE conversation_id = :conversationId)")
    suspend fun hasAnyMessage(conversationId: Long): Boolean

    @Insert
    suspend fun insert(entity: MessageEntity): Long

    @Query("UPDATE messages SET content = :content, trace_json = :traceJson WHERE id = :id")
    suspend fun updateContent(
        id: Long,
        content: String,
        traceJson: String?,
    )

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)

    /**
     * 改这句的上一句。
     *
     * 恢复备份时用：消息按来源 id 重新插入后，上一句要指到新的行。
     */
    @Query("UPDATE messages SET parent_id = :parentId WHERE id = :id")
    suspend fun updateParent(
        id: Long,
        parentId: Long?,
    )
}
